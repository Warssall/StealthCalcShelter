package org.refugio.messenger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.refugio.messenger.crypto.IdentityManager
import org.refugio.messenger.crypto.MessengerCrypto
import org.refugio.messenger.crypto.Padding
import org.refugio.messenger.crypto.SignalStore
import org.refugio.messenger.db.MemoryKv
import org.refugio.messenger.format.B64u
import org.refugio.messenger.format.Msg
import org.signal.libsignal.protocol.DuplicateMessageException
import org.signal.libsignal.protocol.IdentityKeyPair
import java.util.UUID

/**
 * Prueba de ida y vuelta del cifrado de sesión REAL (libsignal: PQXDH +
 * Double Ratchet) entre dos almacenes independientes, ejecutada en JVM.
 */
class SignalRoundTripTest {

    private fun newStore(): SignalStore {
        val store = SignalStore(MemoryKv())
        store.initialize(IdentityKeyPair.generate(), SignalStore.newRegistrationId())
        return store
    }

    private fun decryptDiag(cryptoB: MessengerCrypto, ikA: ByteArray, ct: ByteArray): ByteArray {
        try {
            return cryptoB.decryptFrom(ikA, ct)
        } catch (e: Throwable) {
            val head = ct.take(8).joinToString(" ") { "%02x".format(it) }
            throw AssertionError(
                "decryptFrom falló: ${e.javaClass.name}: ${e.message} | primeros bytes: $head " +
                    "| ikA=${ikA.size}B ct=${ct.size}B", e)
        }
    }

    @Test
    fun x3dhAndDoubleRatchetRoundTrip() {
        val aStore = newStore()
        val bStore = newStore()
        val idA = IdentityManager(aStore)
        val idB = IdentityManager(bStore)
        val cryptoA = MessengerCrypto(aStore)
        val cryptoB = MessengerCrypto(bStore)

        val ikA = aStore.getIdentityKeyPair().publicKey.serialize()
        val ikB = bStore.getIdentityKeyPair().publicKey.serialize()

        // B publica su invitación; A establece sesión (X3DH/PQXDH)
        val (invite, _) = idB.createInvite("relay.example:443", ByteArray(32) { 9 },
            ByteArray(32) { 8 }, "Bob", 3600)
        cryptoA.startSessionFromInvite(invite)

        // Mensaje inicial (PreKeySignalMessage)
        val hello = Msg.hello(
            org.refugio.messenger.format.QueueRef("relay.example:443", ByteArray(32), ByteArray(32)),
            "Ana", null,
        )
        val ct1 = cryptoA.encryptTo(ikB, Padding.pad(hello))
        val pt1 = Padding.unpad(decryptDiag(cryptoB, ikA, ct1))
        assertEquals("hello", Msg.decode(pt1).type)

        // Conversación en ambos sentidos (Double Ratchet)
        for (i in 0 until 5) {
            val msg = Msg.text(ByteArray(16) { i.toByte() }, 1700000000000L + i, "hola $i",
                null, null, false)
            val ct = cryptoA.encryptTo(ikB, Padding.pad(msg))
            val pt = Padding.unpad(cryptoB.decryptFrom(ikA, ct))
            assertEquals("hola $i", Msg.decode(pt).reqStr("body"))

            val reply = Msg.text(ByteArray(16) { (i + 100).toByte() }, 1700000001000L + i,
                "respuesta $i", null, null, false)
            val ct2 = cryptoB.encryptTo(ikA, Padding.pad(reply))
            val pt2 = Padding.unpad(cryptoA.decryptFrom(ikB, ct2))
            assertEquals("respuesta $i", Msg.decode(pt2).reqStr("body"))
        }

        // Reenvío del mismo ciphertext: debe fallar (protección anti-repetición)
        try {
            cryptoB.decryptFrom(ikA, ct1)
            throw AssertionError("debería haber fallado por duplicado")
        } catch (e: DuplicateMessageException) {
            // esperado
        }
    }

    @Test
    fun outOfOrderMessages() {
        val aStore = newStore()
        val bStore = newStore()
        val idB = IdentityManager(bStore)
        val cryptoA = MessengerCrypto(aStore)
        val cryptoB = MessengerCrypto(bStore)
        val ikA = aStore.getIdentityKeyPair().publicKey.serialize()
        val ikB = bStore.getIdentityKeyPair().publicKey.serialize()
        val (invite, _) = idB.createInvite("s:1", ByteArray(32), ByteArray(32), "B", 3600)
        cryptoA.startSessionFromInvite(invite)

        val cts = (0 until 4).map { i ->
            cryptoA.encryptTo(ikB, Padding.pad(
                Msg.text(ByteArray(16) { i.toByte() }, 1000L + i, "m$i", null, null, false)))
        }
        // entrega fuera de orden
        for (i in listOf(2, 0, 3, 1)) {
            val pt = Padding.unpad(decryptDiag(cryptoB, ikA, cts[i]))
            assertEquals("m$i", Msg.decode(pt).reqStr("body"))
        }
    }

    @Test
    fun senderKeyGroupRoundTrip() {
        val aStore = newStore()
        val bStore = newStore()
        val idB = IdentityManager(bStore)
        val cryptoA = MessengerCrypto(aStore)
        val cryptoB = MessengerCrypto(bStore)
        val ikA = aStore.getIdentityKeyPair().publicKey.serialize()
        val ikB = bStore.getIdentityKeyPair().publicKey.serialize()
        val (invite, _) = idB.createInvite("s:1", ByteArray(32), ByteArray(32), "B", 3600)
        cryptoA.startSessionFromInvite(invite)

        val dist = UUID.randomUUID()
        val skdm = cryptoB.createSenderKey(dist)
        cryptoA.processSenderKey(ikB, skdm)

        val inner = Msg.text(ByteArray(16) { 7 }, 2000L, "hola grupo", null, null, false)
        val ct = cryptoB.encryptGroup(dist, Padding.pad(inner))
        val pt = Padding.unpad(cryptoA.decryptGroup(ikB, ct))
        assertEquals("hola grupo", Msg.decode(pt).reqStr("body"))

        // segundo mensaje: avance de la cadena del emisor
        val inner2 = Msg.text(ByteArray(16) { 8 }, 2001L, "segundo", null, null, false)
        val ct2 = cryptoB.encryptGroup(dist, Padding.pad(inner2))
        val pt2 = Padding.unpad(cryptoA.decryptGroup(ikB, ct2))
        assertEquals("segundo", Msg.decode(pt2).reqStr("body"))
    }

    @Test
    fun safetyNumbersAreStable() {
        val aStore = newStore()
        val bStore = newStore()
        val cryptoA = MessengerCrypto(aStore)
        val cryptoB = MessengerCrypto(bStore)
        val ikA = aStore.getIdentityKeyPair().publicKey
        val ikB = bStore.getIdentityKeyPair().publicKey

        val f1 = cryptoA.safetyNumbers(ikA, ikB.serialize(), B64u.encode(ikB.serialize()))
        val f2 = cryptoB.safetyNumbers(ikB, ikA.serialize(), B64u.encode(ikA.serialize()))
        assertTrue(f1.isNotEmpty())
        // ambas partes ven la MISMA huella de conversación (orden invertido)
        assertEquals(f1, f2)
    }
}
