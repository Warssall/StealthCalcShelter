package org.refugio.messenger.crypto

import org.refugio.messenger.db.KvStore
import org.signal.libsignal.protocol.DuplicateMessageException
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.InvalidKeyException
import org.signal.libsignal.protocol.InvalidMessageException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.groups.state.SenderKeyStore
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.KyberPreKeyStore
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyStore
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SessionStore
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyStore
import java.security.SecureRandom
import java.util.UUID

/**
 * Almacén persistente del protocolo Signal (PQXDH + Double Ratchet + Sender
 * Keys) sobre [KvStore]. Todas las claves se guardan serializadas por libsignal
 * dentro de la base de datos cifrada local.
 *
 * Política de confianza de identidades: TOFU (confianza en el primer uso) con
 * bloqueo ante cambios de clave no confirmados por el usuario.
 */
class SignalStore(private val kv: KvStore) : SignalProtocolStore {

    companion object {
        const val DEVICE_ID = 1
        private const val D_IDENTITY = "sig.identity"
        private const val D_REG = "sig.reg"
        private const val D_PREKEY = "sig.prekey"
        private const val D_SPREKEY = "sig.sprekey"
        private const val D_KYBER = "sig.kyber"
        private const val D_KYBER_USED = "sig.kyber.used"
        private const val D_SESSION = "sig.session"
        private const val D_SENDER = "sig.sender"
        private const val D_TRUST = "sig.trust"

        fun newRegistrationId(): Int = SecureRandom().nextInt(16380) + 1
    }

    // -- identidad local ---------------------------------------------------

    fun initialize(identity: IdentityKeyPair, registrationId: Int) {
        kv.put(D_IDENTITY, "local", identity.serialize())
        kv.put(D_REG, "local", registrationId.toString().toByteArray())
    }

    override fun getIdentityKeyPair(): IdentityKeyPair =
        IdentityKeyPair(kv.get(D_IDENTITY, "local")!!)

    override fun getLocalRegistrationId(): Int =
        String(kv.get(D_REG, "local")!!).toInt()

    // -- identidades remotas ----------------------------------------------

    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val key = address.name
        val existing = kv.get(D_TRUST, key)
        val serialized = identityKey.serialize()
        kv.put(D_TRUST, key, serialized)
        return if (existing != null && !existing.contentEquals(serialized)) {
            IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        } else {
            IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        }
    }

    override fun isTrustedIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
        direction: IdentityKeyStore.Direction,
    ): Boolean {
        val existing = kv.get(D_TRUST, address.name) ?: return true // TOFU
        return existing.contentEquals(identityKey.serialize())
    }

    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? {
        val stored = kv.get(D_TRUST, address.name) ?: return null
        return try {
            IdentityKey(ECPublicKey(stored))
        } catch (e: InvalidKeyException) {
            null
        }
    }

    override fun recordReceivedIdentity(address: SignalProtocolAddress, identityKey: IdentityKey) {
        // Solo sesiones archivadas: se conserva la identidad registrada.
    }

    /** El usuario acepta manualmente una identidad reemplazada (verificación). */
    fun acceptNewIdentity(address: SignalProtocolAddress, identityKey: IdentityKey) {
        kv.put(D_TRUST, address.name, identityKey.serialize())
    }

    // -- preclaves ---------------------------------------------------------

    override fun loadPreKey(preKeyId: Int): PreKeyRecord {
        val stored = kv.get(D_PREKEY, preKeyId.toString())
            ?: throw InvalidKeyIdException("no prekey $preKeyId")
        return PreKeyRecord(stored)
    }

    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) {
        kv.put(D_PREKEY, preKeyId.toString(), record.serialize())
    }

    override fun containsPreKey(preKeyId: Int): Boolean = kv.get(D_PREKEY, preKeyId.toString()) != null

    override fun removePreKey(preKeyId: Int) {
        kv.del(D_PREKEY, preKeyId.toString())
    }

    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord {
        val stored = kv.get(D_SPREKEY, signedPreKeyId.toString())
            ?: throw InvalidKeyIdException("no signed prekey $signedPreKeyId")
        return SignedPreKeyRecord(stored)
    }

    override fun loadSignedPreKeys(): List<SignedPreKeyRecord> =
        kv.keys(D_SPREKEY).map { SignedPreKeyRecord(kv.get(D_SPREKEY, it)!!) }

    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) {
        kv.put(D_SPREKEY, signedPreKeyId.toString(), record.serialize())
    }

    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean =
        kv.get(D_SPREKEY, signedPreKeyId.toString()) != null

    override fun removeSignedPreKey(signedPreKeyId: Int) {
        kv.del(D_SPREKEY, signedPreKeyId.toString())
    }

    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord {
        val stored = kv.get(D_KYBER, kyberPreKeyId.toString())
            ?: throw InvalidKeyIdException("no kyber prekey $kyberPreKeyId")
        return KyberPreKeyRecord(stored)
    }

    override fun loadKyberPreKeys(): List<KyberPreKeyRecord> =
        kv.keys(D_KYBER).map { KyberPreKeyRecord(kv.get(D_KYBER, it)!!) }

    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) {
        kv.put(D_KYBER, kyberPreKeyId.toString(), record.serialize())
    }

    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean =
        kv.get(D_KYBER, kyberPreKeyId.toString()) != null

    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val tuple = "$kyberPreKeyId/$signedPreKeyId/${baseKey.serialize().joinToString("")}"
        if (kv.get(D_KYBER_USED, tuple) != null) {
            throw ReusedBaseKeyException("reused base key for kyber prekey $kyberPreKeyId")
        }
        kv.put(D_KYBER_USED, tuple, byteArrayOf(1))
        kv.del(D_KYBER, kyberPreKeyId.toString())
    }

    // -- sesiones ----------------------------------------------------------

    override fun loadSession(address: SignalProtocolAddress): SessionRecord {
        val stored = kv.get(D_SESSION, sessionKey(address))
        return if (stored != null) SessionRecord(stored) else SessionRecord()
    }

    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> =
        addresses.map { addr ->
            val stored = kv.get(D_SESSION, sessionKey(addr))
                ?: throw NoSessionException(addr, "no session")
            SessionRecord(stored)
        }

    override fun getSubDeviceSessions(name: String): List<Int> {
        val prefix = "$name/"
        return kv.keys(D_SESSION)
            .filter { it.startsWith(prefix) }
            .mapNotNull { it.substring(prefix.length).toIntOrNull() }
    }

    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) {
        kv.put(D_SESSION, sessionKey(address), record.serialize())
    }

    override fun containsSession(address: SignalProtocolAddress): Boolean =
        kv.get(D_SESSION, sessionKey(address)) != null

    override fun deleteSession(address: SignalProtocolAddress) {
        kv.del(D_SESSION, sessionKey(address))
    }

    override fun deleteAllSessions(name: String) {
        val prefix = "$name/"
        kv.keys(D_SESSION).filter { it.startsWith(prefix) }.forEach { kv.del(D_SESSION, it) }
    }

    private fun sessionKey(address: SignalProtocolAddress): String =
        "${address.name}/${address.deviceId}"

    // -- sender keys (grupos) ---------------------------------------------

    override fun storeSenderKey(address: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) {
        kv.put(D_SENDER, senderKeyKey(address, distributionId), record.serialize())
    }

    override fun loadSenderKey(address: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? {
        val stored = kv.get(D_SENDER, senderKeyKey(address, distributionId)) ?: return null
        return try {
            SenderKeyRecord(stored)
        } catch (e: InvalidMessageException) {
            null
        }
    }

    private fun senderKeyKey(address: SignalProtocolAddress, distributionId: UUID): String =
        "${address.name}/${address.deviceId}/${distributionId}"
}
