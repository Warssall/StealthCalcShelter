package org.refugio.messenger.security

import android.content.Context
import android.util.Log
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONObject
import org.refugio.messenger.crypto.Argon2
import org.refugio.messenger.db.Db
import java.io.File
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Bóveda de claves: generación, envoltura y ciclo de vida de la DEK (clave de
 * cifrado de la base de datos local y de los adjuntos).
 *
 * - La DEK es aleatoria (32 bytes) y solo existe en claro desbloqueada.
 * - Se envuelve con (a) una clave Keystore ligada a biometría fuerte y
 *   (b) una clave derivada de la contraseña maestra con Argon2id.
 * - Al bloquear: se cierra la base de datos y se sobrescribe la DEK en memoria.
 */
class Vault(private val context: Context) {

    companion object {
        private const val TAG = "RefugioVault"
        private const val VAULT_FILE = "vault.json"
        private const val KDF_M = 65536
        private const val KDF_T = 3
        private const val KDF_P = 1
    }

    data class UnlockResult(val ok: Boolean, val message: String? = null)

    private val rng = SecureRandom()
    private val keystore = KeystoreWrap("refugio_dek_wrap")

    private var dek: ByteArray? = null
    private var db: Db? = null

    val isUnlocked: Boolean get() = dek != null
    val database: Db get() = db ?: error(" bóveda bloqueada")

    private fun vaultFile() = File(context.filesDir, VAULT_FILE)

    // -- persistencia de la cabecera (no secreta: solo material envuelto) --

    private fun loadHeader(): JSONObject {
        val f = vaultFile()
        return if (f.exists()) JSONObject(f.readText()) else JSONObject()
    }

    private fun saveHeader(o: JSONObject) {
        vaultFile().writeText(o.toString())
    }

    fun isSetUp(): Boolean = vaultFile().exists()
    fun hasBiometric(): Boolean = loadHeader().optJSONObject("wrapBio") != null

    // -- creación ----------------------------------------------------------

    fun create(passphrase: ByteArray, enableBiometric: Boolean) {
        require(!isSetUp()) { "la bóveda ya existe" }
        val newDek = ByteArray(32).also { rng.nextBytes(it) }
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val kek = Argon2.derive(passphrase, salt, KDF_M, KDF_T, KDF_P)

        val wrapIv = ByteArray(12).also { rng.nextBytes(it) }
        val wrapPass = aesGcm(Cipher.ENCRYPT_MODE, kek, wrapIv, newDek, "refugio-vault-v1")

        val header = JSONObject()
            .put("kdf", JSONObject()
                .put("m", KDF_M).put("t", KDF_T).put("p", KDF_P)
                .put("salt", org.refugio.messenger.format.B64u.encode(salt)))
            .put("wrapPass", JSONObject()
                .put("iv", org.refugio.messenger.format.B64u.encode(wrapIv))
                .put("ct", org.refugio.messenger.format.B64u.encode(wrapPass)))
            .put("failCount", 0)

        if (enableBiometric) {
            keystore.ensureKey()
            val cipher = keystore.wrapCipher()
            val ct = cipher.doFinal(newDek)
            header.put("wrapBio", JSONObject()
                .put("iv", org.refugio.messenger.format.B64u.encode(cipher.iv))
                .put("ct", org.refugio.messenger.format.B64u.encode(ct)))
        }
        saveHeader(header)
        openWith(newDek)
        Arrays.fill(kek, 0)
    }

    // -- desbloqueo --------------------------------------------------------

    fun unlockWithPassphrase(passphrase: ByteArray): UnlockResult {
        val header = loadHeader()
        val failCount = header.optInt("failCount", 0)
        if (failCount >= 5) {
            val wait = 1L shl minOf(failCount - 5, 10)
            val last = header.optLong("lastFail", 0)
            if (System.currentTimeMillis() - last < wait * 1000) {
                return UnlockResult(false, "Demasiados intentos. Espera ${wait}s.")
            }
        }
        val kdf = header.getJSONObject("kdf")
        val salt = org.refugio.messenger.format.B64u.decode(kdf.getString("salt"))
        val kek = Argon2.derive(passphrase, salt, kdf.getInt("m"), kdf.getInt("t"), kdf.getInt("p"))
        val wrap = header.getJSONObject("wrapPass")
        val iv = org.refugio.messenger.format.B64u.decode(wrap.getString("iv"))
        val ct = org.refugio.messenger.format.B64u.decode(wrap.getString("ct"))
        val result = try {
            val unwrapped = aesGcm(Cipher.DECRYPT_MODE, kek, iv, ct, "refugio-vault-v1")
            openWith(unwrapped)
            UnlockResult(true)
        } catch (e: Exception) {
            header.put("failCount", failCount + 1)
                .put("lastFail", System.currentTimeMillis())
            saveHeader(header)
            UnlockResult(false, "Contraseña incorrecta")
        }
        Arrays.fill(kek, 0)
        return result
    }

    /** Desbloqueo biométrico: la biometría autoriza el uso de la clave Keystore. */
    fun unlockWithBiometric(activity: FragmentActivity, onResult: (UnlockResult) -> Unit) {
        val header = loadHeader()
        val wrap = header.optJSONObject("wrapBio")
            ?: return onResult(UnlockResult(false, "Sin biometría configurada"))
        if (!keystore.exists()) {
            return onResult(UnlockResult(false, "La clave biométrica ya no es válida; usa la contraseña"))
        }
        val iv = org.refugio.messenger.format.B64u.decode(wrap.getString("iv"))
        val ct = org.refugio.messenger.format.B64u.decode(wrap.getString("ct"))
        val cipher = try {
            keystore.unwrapCipher(iv)
        } catch (e: Exception) {
            return onResult(UnlockResult(false, "Clave biométrica inválida; usa la contraseña"))
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    try {
                        val unwrapped = result.cryptoObject!!.cipher!!.doFinal(ct)
                        openWith(unwrapped)
                        onResult(UnlockResult(true))
                    } catch (e: Exception) {
                        onResult(UnlockResult(false, "Error al descifrar la bóveda"))
                    }
                }

                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    onResult(UnlockResult(false, msg.toString()))
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Allwars Tries Chat")
            .setSubtitle("Desbloquea para acceder a tus mensajes")
            .setNegativeButtonText("Usar contraseña")
            .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun openWith(newDek: ByteArray) {
        db?.close()
        dek = newDek
        db = Db.open(context, newDek.copyOf())
    }

    // -- bloqueo y gestión -------------------------------------------------

    /** Cierra la base y sobrescribe la DEK en la medida en que la JVM lo permite. */
    fun lock() {
        try {
            db?.close()
        } catch (e: Exception) {
            Log.w(TAG, "error al cerrar la base")
        }
        db = null
        dek?.let { Arrays.fill(it, 0) }
        dek = null
    }

    /** Cambia la contraseña maestra (reenvuelve la DEK). */
    fun changePassphrase(old: ByteArray, new: ByteArray): UnlockResult {
        val current = dek ?: return UnlockResult(false, "Bóveda bloqueada")
        val check = unlockWithPassphrase(old)
        if (!check.ok) return check
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val kek = Argon2.derive(new, salt, KDF_M, KDF_T, KDF_P)
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val ct = aesGcm(Cipher.ENCRYPT_MODE, kek, iv, current, "refugio-vault-v1")
        val header = loadHeader()
        header.put("kdf", JSONObject().put("m", KDF_M).put("t", KDF_T).put("p", KDF_P)
            .put("salt", org.refugio.messenger.format.B64u.encode(salt)))
        header.put("wrapPass", JSONObject()
            .put("iv", org.refugio.messenger.format.B64u.encode(iv))
            .put("ct", org.refugio.messenger.format.B64u.encode(ct)))
        header.put("failCount", 0)
        saveHeader(header)
        Arrays.fill(kek, 0)
        return UnlockResult(true)
    }

    /** Habilita/deshabilita el envoltorio biométrico de la DEK actual. */
    fun setBiometric(enabled: Boolean): Boolean {
        val current = dek ?: return false
        val header = loadHeader()
        if (enabled) {
            try {
                keystore.ensureKey()
                val cipher = keystore.wrapCipher()
                val ct = cipher.doFinal(current)
                header.put("wrapBio", JSONObject()
                    .put("iv", org.refugio.messenger.format.B64u.encode(cipher.iv))
                    .put("ct", org.refugio.messenger.format.B64u.encode(ct)))
            } catch (e: Exception) {
                Log.w(TAG, "no se pudo crear la clave biométrica")
                return false
            }
        } else {
            header.remove("wrapBio")
            keystore.delete()
        }
        saveHeader(header)
        return true
    }

    fun wipeAll() {
        lock()
        vaultFile().delete()
        keystore.delete()
        context.deleteDatabase("refugio.db")
    }

    private fun aesGcm(mode: Int, key: ByteArray, iv: ByteArray, input: ByteArray, aad: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(input)
    }
}
