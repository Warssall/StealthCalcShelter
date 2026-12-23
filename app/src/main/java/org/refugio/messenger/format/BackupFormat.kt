package org.refugio.messenger.format

import org.refugio.messenger.crypto.Argon2
import org.refugio.messenger.crypto.ChunkedAead
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RMP-BAK v1 — copias de seguridad con contraseña (protocol/SPEC.md §8).
 *
 * KEK = Argon2id(contraseña, salt, m, t, p, 32)
 * wrapped = AES-256-GCM(KEK, iv, FK); volcado = flujo RMP-CA con clave FK.
 */
object BackupFormat {
    private val MAGIC = "RBAK1\n".toByteArray(Charsets.US_ASCII)
    private val WRAP_AAD = "refugio-bak-v1".toByteArray(Charsets.US_ASCII)

    fun create(passphrase: ByteArray, plaintext: ByteArray): ByteArray {
        val rng = SecureRandom()
        val fk = ByteArray(32).also { rng.nextBytes(it) }
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        return create(passphrase, plaintext, fk, salt, iv)
    }

    fun create(
        passphrase: ByteArray, plaintext: ByteArray,
        fk: ByteArray, salt: ByteArray, iv: ByteArray,
        m: Int = 65536, t: Int = 3, p: Int = 1,
    ): ByteArray {
        require(fk.size == 32 && salt.size == 16 && iv.size == 12)
        val kek = Argon2.derive(passphrase, salt, m, t, p)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(WRAP_AAD)
        val wrapped = cipher.doFinal(fk)
        val header = MAGIC +
            "${B64u.encode(salt)} $m $t $p ${B64u.encode(iv)} ${B64u.encode(wrapped)}\n"
                .toByteArray(Charsets.US_ASCII)
        val body = ChunkedAead.encrypt(fk, plaintext)
        return header + body
    }

    fun restore(passphrase: ByteArray, blob: ByteArray): ByteArray {
        val text = String(blob, Charsets.ISO_8859_1)
        require(text.startsWith("RBAK1\n")) { "no es una copia RMP-BAK" }
        var nl = -1
        var i = MAGIC.size
        while (i < blob.size) {
            if (blob[i] == '\n'.code.toByte()) {
                nl = i
                break
            }
            i++
        }
        require(nl > 0) { "cabecera inválida" }
        val parts = String(blob, MAGIC.size, nl - MAGIC.size, Charsets.US_ASCII).split(" ")
        require(parts.size == 6) { "cabecera inválida" }
        val salt = B64u.decode(parts[0])
        val m = parts[1].toInt()
        val t = parts[2].toInt()
        val p = parts[3].toInt()
        val iv = B64u.decode(parts[4])
        val wrapped = B64u.decode(parts[5])
        val kek = Argon2.derive(passphrase, salt, m, t, p)
        val fk = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(WRAP_AAD)
            cipher.doFinal(wrapped)
        } catch (e: Exception) {
            throw IllegalArgumentException("contraseña incorrecta o copia manipulada", e)
        }
        return ChunkedAead.decrypt(fk, blob.copyOfRange(nl + 1, blob.size))
    }
}
