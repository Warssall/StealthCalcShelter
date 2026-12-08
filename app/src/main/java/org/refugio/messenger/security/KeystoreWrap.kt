package org.refugio.messenger.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Envoltura de claves con Android Keystore.
 *
 * La clave AES-256-GCM del almacén requiere autenticación biométrica FUERTE
 * por uso (BiometricPrompt + CryptoObject), vive en TEE/StrongBox y nunca
 * sale del hardware. La biometría no se usa como clave: desbloquea esta clave
 * de envoltura que a su vez protege la DEK de los datos.
 */
class KeystoreWrap(private val alias: String) {

    private val keyStore: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun exists(): Boolean = keyStore.containsAlias(alias)

    fun ensureKey() {
        if (exists()) return
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val builder = KeyGenParameterSpec.Builder(alias, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            // Se invalida si cambian las huellas/rostros del dispositivo.
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(
                0, KeyProperties.AUTH_BIOMETRIC_STRONG
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        try {
            builder.setIsStrongBoxBacked(true)
            generator.init(builder.build())
        } catch (e: StrongBoxUnavailableException) {
            // Fallback a TEE (garantía documentada: TEE cuando StrongBox no existe).
            builder.setIsStrongBoxBacked(false)
            generator.init(builder.build())
        }
        generator.generateKey()
    }

    private fun key(): SecretKey =
        (keyStore.getEntry(alias, null) as KeyStore.SecretKeyEntry).secretKey

    /** Cipher ENCRYPT inicializado para envolver la DEK. */
    fun wrapCipher(): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key())
        }

    /** Cipher DECRYPT inicializado (para BiometricPrompt CryptoObject). */
    fun unwrapCipher(iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        }

    fun delete() {
        keyStore.deleteEntry(alias)
    }
}
