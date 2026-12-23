package org.refugio.messenger.crypto

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RMP-CA v1 — cifrado autenticado por bloques (protocol/SPEC.md §4).
 *
 * AES-256-GCM por bloque de 1 MiB con subclaves e IV derivados con HKDF-SHA256
 * (RFC 5869). Determinista dada FK: los bytes coinciden con los vectores de
 * prueba generados por la implementación de referencia en Python.
 */
object ChunkedAead {
    const val CHUNK = 1048576
    private val MAGIC = byteArrayOf(0x52, 0x43, 0x41, 0x31) // "RCA1"

    private fun hkdf(ikm: ByteArray, salt: ByteArray?, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val zeros = ByteArray(32)
        mac.init(SecretKeySpec(salt ?: zeros, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        var t = ByteArray(0)
        val okm = ByteArrayOutputStream()
        var counter = 1
        while (okm.size() < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(byteArrayOf(counter.toByte()))
            t = mac.doFinal()
            okm.write(t)
            counter++
        }
        return okm.toByteArray().copyOf(length)
    }

    private fun subkey(key: ByteArray, index: Int): Pair<ByteArray, ByteArray> {
        require(key.size == 32) { "FK debe tener 32 bytes" }
        val info = "refugio-ca-v1|".toByteArray(Charsets.US_ASCII) +
            ByteBuffer.allocate(4).putInt(index).array()
        val okm = hkdf(key, null, info, 44)
        return okm.copyOfRange(0, 32) to okm.copyOfRange(32, 44)
    }

    fun encrypt(key: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { dos ->
            dos.write(MAGIC)
            dos.writeInt(CHUNK)
            val total = maxOf(1, (plaintext.size + CHUNK - 1) / CHUNK)
            for (i in 0 until total) {
                val pt = plaintext.copyOfRange(i * CHUNK, minOf((i + 1) * CHUNK, plaintext.size))
                val last = if (i == total - 1) 1 else 0
                val (sub, iv) = subkey(key, i)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.ENCRYPT_MODE, SecretKeySpec(sub, "AES"),
                    GCMParameterSpec(128, iv)
                )
                cipher.updateAAD(header(i, last) + aad)
                val ct = cipher.doFinal(pt)
                dos.writeInt(ct.size)
                dos.write(ct)
            }
        }
        return out.toByteArray()
    }

    fun decrypt(key: ByteArray, blob: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val buf = ByteBuffer.wrap(blob)
        require(blob.size >= 8 && String(blob, 0, 4) == "RCA1") { "formato RMP-CA inválido" }
        buf.position(4)
        val chunkSize = buf.int
        require(chunkSize == CHUNK) { "tamaño de bloque no soportado" }
        val frames = ArrayList<ByteArray>()
        while (buf.hasRemaining()) {
            require(buf.remaining() >= 4) { "bloque truncado" }
            val len = buf.int
            require(len >= 16 && buf.remaining() >= len) { "bloque truncado" }
            val ct = ByteArray(len)
            buf.get(ct)
            frames.add(ct)
        }
        require(frames.isNotEmpty()) { "flujo vacío" }
        val out = ByteArrayOutputStream()
        for ((i, ct) in frames.withIndex()) {
            val last = if (i == frames.size - 1) 1 else 0
            val (sub, iv) = subkey(key, i)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            try {
                cipher.init(
                    Cipher.DECRYPT_MODE, SecretKeySpec(sub, "AES"),
                    GCMParameterSpec(128, iv)
                )
                cipher.updateAAD(header(i, last) + aad)
                out.write(cipher.doFinal(ct))
            } catch (e: Exception) {
                throw IllegalArgumentException("autenticación fallida en el bloque $i", e)
            }
        }
        return out.toByteArray()
    }

    private fun header(index: Int, last: Int): ByteArray =
        ByteBuffer.allocate(5).putInt(index).put(last.toByte()).array()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { SecureRandom().nextBytes(it) }
}
