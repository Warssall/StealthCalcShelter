package org.refugio.messenger

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.refugio.messenger.crypto.Argon2
import org.refugio.messenger.crypto.ChunkedAead
import org.refugio.messenger.crypto.Padding
import org.refugio.messenger.format.B64u
import org.refugio.messenger.format.Invite
import org.refugio.messenger.format.InviteCodec
import org.refugio.messenger.format.Msg

/**
 * Verifica la implementación Kotlin contra los vectores de prueba generados
 * por la implementación de referencia en Python (protocol/test-vectors.json).
 */
class ProtocolVectorsTest {

    private fun vectors(): JSONObject {
        val text = javaClass.classLoader!!.getResourceAsStream("test-vectors.json")!!
            .bufferedReader().readText()
        return JSONObject(text)
    }

    private fun hex(s: String): ByteArray {
        val out = ByteArray(s.length / 2)
        for (i in out.indices) out[i] = s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        return out
    }

    @Test
    fun b64uVectors() {
        val v = vectors().getJSONArray("b64u")
        for (i in 0 until v.length()) {
            val case = v.getJSONObject(i)
            val input = hex(case.getString("in"))
            assertEquals(case.getString("out"), B64u.encode(input))
            assertTrue(input.contentEquals(B64u.decode(case.getString("out"))))
        }
    }

    @Test
    fun paddingVectors() {
        val v = vectors().getJSONArray("padding")
        for (i in 0 until v.length()) {
            val case = v.getJSONObject(i)
            val input = hex(case.getString("in"))
            val expected = hex(case.getString("out"))
            val padded = Padding.pad(input)
            assertTrue(padded.contentEquals(expected))
            assertTrue(Padding.unpad(padded).contentEquals(input))
        }
    }

    @Test
    fun chunkedAeadVectors() {
        val v = vectors().getJSONObject("chunked_aead")
        val key = hex(v.getString("key"))
        val cases = v.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val n = case.getInt("plaintext_len")
            val pt = ByteArray(n) { ((it * 7 + 3) % 256).toByte() }
            val aad = hex(case.getString("aad"))
            val blob = ChunkedAead.encrypt(key, pt, aad)
            val sha = java.security.MessageDigest.getInstance("SHA-256").digest(blob)
            assertEquals(case.getString("ciphertext_sha256"), sha.joinToString("") { "%02x".format(it) })
            assertEquals(case.getInt("ciphertext_len"), blob.size)
            assertTrue(ChunkedAead.decrypt(key, blob, aad).contentEquals(pt))
        }
    }

    @Test
    fun chunkedAeadDeterministic() {
        val key = ByteArray(32) { it.toByte() }
        val pt = "vector determinista".toByteArray()
        assertTrue(ChunkedAead.encrypt(key, pt).contentEquals(ChunkedAead.encrypt(key, pt)))
    }

    @Test
    fun inviteVector() {
        val v = vectors().getJSONObject("invite")
        val fields = v.getJSONObject("fields")
        val invite = Invite(
            lid = hex(fields.getString("lid")),
            srv = fields.getString("srv"),
            qid = hex(fields.getString("qid")),
            wtok = hex(fields.getString("wtok")),
            ik = hex(fields.getString("ik")),
            reg = fields.getInt("reg"),
            dev = fields.getInt("dev"),
            spkId = fields.getInt("spk_id"),
            spk = hex(fields.getString("spk")),
            spkSig = hex(fields.getString("spk_sig")),
            kyId = fields.getInt("ky_id"),
            ky = hex(fields.getString("ky")),
            kySig = hex(fields.getString("ky_sig")),
            opkId = fields.getInt("opk_id"),
            opk = hex(fields.getString("opk")),
            alias = fields.getString("alias"),
            exp = fields.getLong("exp"),
        )
        // byte-exacto con la referencia Python
        assertEquals(v.getString("link"), InviteCodec.encodeLink(invite))
        // ida y vuelta
        val parsed = InviteCodec.parseLink(v.getString("link"))
        assertEquals(invite, parsed)
    }

    @Test
    fun messageVectors() {
        val v = vectors().getJSONObject("messages")
        val textHex = v.getString("text_hex")
        val mid = ByteArray(16) { 1 }
        val text = Msg.text(mid, 1700000000000L, "hola", null, 60, false)
        assertEquals(textHex, text.joinToString("") { "%02x".format(it) })
        val parsed = Msg.decode(text)
        assertEquals("text", parsed.type)
        assertEquals("hola", parsed.reqStr("body"))

        val helloHex = v.getString("hello_hex")
        val hello = Msg.hello(
            org.refugio.messenger.format.QueueRef("r.example:443", ByteArray(32) { 2 }, ByteArray(32) { 3 }),
            "Ana", null,
        )
        assertEquals(helloHex, hello.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun argon2idVector() {
        val v = vectors().getJSONObject("argon2id")
        val derived = Argon2.derive(
            hex(v.getString("password")),
            hex(v.getString("salt")),
            v.getInt("m"), v.getInt("t"), v.getInt("p"),
        )
        assertEquals(v.getString("derived_hex"), derived.joinToString("") { "%02x".format(it) })
    }
}
