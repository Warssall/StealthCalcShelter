package org.refugio.messenger.format

import java.util.Base64

/** Base64 URL-safe sin relleno (RMP §2). El decodificador acepta relleno y alfabeto estándar. */
object B64u {
    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()

    fun encode(data: ByteArray): String = enc.encodeToString(data)

    /** Base64 estándar con relleno: formato exacto de los tokens del servidor. */
    fun encodeStd(data: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(data)

    fun decode(text: String): ByteArray {
        val t = text.trim().replace('+', '-').replace('/', '_').trimEnd('=')
        val padded = t + "=".repeat((4 - t.length % 4) % 4)
        return try {
            dec.decode(padded)
        } catch (e: IllegalArgumentException) {
            // alfabeto estándar con relleno
            Base64.getDecoder().decode(text.trim())
        }
    }
}
