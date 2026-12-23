package org.refugio.messenger

import org.junit.Assert.assertTrue
import org.junit.Test
import org.refugio.messenger.format.BackupFormat

class BackupFormatTest {

    @Test
    fun roundTrip() {
        val pass = "contraseña de prueba".toByteArray(Charsets.UTF_8)
        val data = ByteArray(10000) { (it % 251).toByte() }
        val fk = ByteArray(32) { it.toByte() }
        val salt = ByteArray(16) { (it + 1).toByte() }
        val iv = ByteArray(12) { (it + 2).toByte() }
        // Parámetros KDF pequeños para la prueba (producción: m=65536,t=3,p=1)
        val blob = BackupFormat.create(pass, data, fk, salt, iv, m = 8192, t = 2, p = 1)
        assertTrue(String(blob, Charsets.ISO_8859_1).startsWith("RBAK1\n"))
        val restored = BackupFormat.restore(pass, blob)
        assertTrue(restored.contentEquals(data))
    }

    @Test(expected = IllegalArgumentException::class)
    fun wrongPasswordFails() {
        val blob = BackupFormat.create("secreta".toByteArray(), "datos".toByteArray(),
            ByteArray(32) { 3 }, ByteArray(16) { 4 }, ByteArray(12) { 5 }, m = 8192, t = 2, p = 1)
        BackupFormat.restore("equivocada".toByteArray(), blob)
    }

    @Test(expected = IllegalArgumentException::class)
    fun tamperFails() {
        val blob = BackupFormat.create("secreta".toByteArray(), "datos".toByteArray(),
            ByteArray(32) { 3 }, ByteArray(16) { 4 }, ByteArray(12) { 5 }, m = 8192, t = 2, p = 1)
        val mutated = blob.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0x40).toByte() }
        BackupFormat.restore("secreta".toByteArray(), mutated)
    }
}
