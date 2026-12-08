package org.refugio.messenger.crypto

import org.refugio.messenger.format.B64u
import org.refugio.messenger.format.Invite
import org.signal.libsignal.protocol.UsePqRatchet
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator
import org.signal.libsignal.protocol.groups.GroupCipher
import org.signal.libsignal.protocol.groups.GroupSessionBuilder
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SenderKeyDistributionMessage
import org.signal.libsignal.protocol.message.SignalMessage
import java.util.UUID

/**
 * Orquestación del cifrado de sesión: PQXDH + Double Ratchet (conversaciones
 * 1:1) y Sender Keys (grupos), todo proporcionado por libsignal.
 *
 * Los nombres de dirección de libsignal son el identificador de identidad
 * (base64url de la clave pública). No existen identificadores globales.
 */
class MessengerCrypto(private val store: SignalStore) {

    val localAddress: SignalProtocolAddress
        get() = SignalProtocolAddress(
            B64u.encode(store.getIdentityKeyPair().publicKey.serialize()),
            SignalStore.DEVICE_ID
        )

    fun addressFor(ik: ByteArray): SignalProtocolAddress =
        SignalProtocolAddress(B64u.encode(ik), SignalStore.DEVICE_ID)

    /** Lado del emisor: establece sesión (X3DH/PQXDH) desde un enlace recibido. */
    fun startSessionFromInvite(invite: Invite) {
        val remote = addressFor(invite.ik)
        SessionBuilder(store, remote).process(
            IdentityManager(store).bundleFromInvite(invite), UsePqRatchet.YES
        )
    }

    fun hasSession(ik: ByteArray): Boolean = store.containsSession(addressFor(ik))

    /**
     * En libsignal ≥ 0.76 la cabecera ya no codifica el tipo de mensaje (ambos
     * formatos v4 empiezan por 0x44); se distingue por la estructura: se intenta
     * PreKeySignalMessage y se cae a SignalMessage si el parseo falla.
     */
    private fun preKeyOrNull(ciphertext: ByteArray): PreKeySignalMessage? =
        try {
            PreKeySignalMessage(ciphertext)
        } catch (e: Exception) {
            null
        }

    /** Descifra un mensaje PreKey entrante sin contacto aún registrado.
     *  Devuelve (identidad del emisor, plaintext sin relleno). */
    fun decryptFromAny(ciphertext: ByteArray): Pair<ByteArray, ByteArray> {
        val prekey = requireNotNull(preKeyOrNull(ciphertext)) { "se esperaba un PreKeySignalMessage" }
        val ik = prekey.identityKey.serialize()
        val padded = SessionCipher(store, addressFor(ik)).decrypt(prekey, UsePqRatchet.YES)
        return ik to org.refugio.messenger.crypto.Padding.unpad(padded)
    }

    /** Cifra un mensaje de aplicación (ya rellenado con RMP-PAD). */
    fun encryptTo(ik: ByteArray, paddedPlaintext: ByteArray): ByteArray {
        val cipher = SessionCipher(store, addressFor(ik))
        return cipher.encrypt(paddedPlaintext).serialize()
    }

    /** Descifra un mensaje entrante (PreKeySignalMessage o SignalMessage). */
    fun decryptFrom(ik: ByteArray, ciphertext: ByteArray): ByteArray {
        require(ciphertext.isNotEmpty()) { "ciphertext vacío" }
        val cipher = SessionCipher(store, addressFor(ik))
        val prekey = preKeyOrNull(ciphertext)
        return if (prekey != null) {
            cipher.decrypt(prekey, UsePqRatchet.YES)
        } else {
            cipher.decrypt(SignalMessage(ciphertext))
        }
    }

    // -- grupos (Sender Keys) ---------------------------------------------

    /** Crea la cadena de emisor del grupo y devuelve el SKDM serializado. */
    fun createSenderKey(distId: UUID): ByteArray =
        GroupSessionBuilder(store).create(localAddress, distId).serialize()

    /** Procesa un SKDM recibido de otro miembro. */
    fun processSenderKey(senderIk: ByteArray, skdmBytes: ByteArray) {
        GroupSessionBuilder(store).process(
            addressFor(senderIk),
            SenderKeyDistributionMessage(skdmBytes),
        )
    }

    fun encryptGroup(distId: UUID, paddedPlaintext: ByteArray): ByteArray =
        GroupCipher(store, localAddress).encrypt(distId, paddedPlaintext).serialize()

    fun decryptGroup(senderIk: ByteArray, ciphertext: ByteArray): ByteArray =
        GroupCipher(store, addressFor(senderIk)).decrypt(ciphertext)

    // -- verificación de contactos ----------------------------------------

    /** Números de seguridad (huella numérica de libsignal) de la conversación. */
    fun safetyNumbers(localIk: IdentityKey, remoteIk: ByteArray, remoteName: String): String {
        val gen = NumericFingerprintGenerator(5200)
        val localName = B64u.encode(localIk.serialize())
        val fp = gen.createFor(
            2,
            localName.toByteArray(Charsets.UTF_8),
            localIk,
            remoteName.toByteArray(Charsets.UTF_8),
            IdentityKey(org.signal.libsignal.protocol.ecc.ECPublicKey(remoteIk)),
        )
        return fp.displayableFingerprint.displayText
    }
}
