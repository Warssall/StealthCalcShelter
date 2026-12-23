package org.refugio.messenger.crypto

import org.refugio.messenger.format.Invite
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.security.SecureRandom

/**
 * Creación y mantenimiento de la identidad local y de las preclaves PQXDH.
 * Todo se genera en el dispositivo; no existe registro centralizado.
 */
class IdentityManager(private val store: SignalStore) {

    private val rng = SecureRandom()

    fun randomId(): Int = rng.nextInt(0xFFFFFF) + 1

    /** Genera una identidad local nueva (X25519/Ed25519 vía libsignal). */
    fun createIdentity(): IdentityKeyPair {
        val identity = IdentityKeyPair.generate()
        store.initialize(identity, SignalStore.newRegistrationId())
        return identity
    }

    fun currentIdentity(): IdentityKeyPair = store.getIdentityKeyPair()

    data class PreKeySet(
        val preKeyId: Int,
        val preKeyPair: ECKeyPair,
        val signedPreKeyId: Int,
        val signedPreKey: SignedPreKeyRecord,
        val kyberPreKeyId: Int,
        val kyberPreKey: KyberPreKeyRecord,
    )

    /** Genera y almacena un juego completo de preclaves (una X25519 de un solo uso). */
    fun generatePreKeys(): PreKeySet {
        val identity = store.getIdentityKeyPair()
        val preKeyId = randomId()
        val spkId = randomId()
        val kyId = randomId()

        val preKeyPair = ECKeyPair.generate()
        val spkPair = ECKeyPair.generate()
        val spkSig = identity.privateKey.calculateSignature(spkPair.publicKey.serialize())
        val spk = SignedPreKeyRecord(spkId, System.currentTimeMillis(), spkPair, spkSig)

        val kyPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val kySig = identity.privateKey.calculateSignature(kyPair.publicKey.serialize())
        val ky = KyberPreKeyRecord(kyId, System.currentTimeMillis(), kyPair, kySig)

        store.storePreKey(preKeyId, PreKeyRecord(preKeyId, preKeyPair))
        store.storeSignedPreKey(spkId, spk)
        store.storeKyberPreKey(kyId, ky)
        return PreKeySet(preKeyId, preKeyPair, spkId, spk, kyId, ky)
    }

    /** Construye el PreKeyBundle que se transmite en el enlace de invitación. */
    fun buildBundle(keys: PreKeySet): PreKeyBundle {
        val identity = store.getIdentityKeyPair()
        return PreKeyBundle(
            store.getLocalRegistrationId(),
            SignalStore.DEVICE_ID,
            keys.preKeyId,
            keys.preKeyPair.publicKey,
            keys.signedPreKeyId,
            keys.signedPreKey.keyPair.publicKey,
            keys.signedPreKey.signature,
            identity.publicKey,
            keys.kyberPreKeyId,
            keys.kyberPreKey.keyPair.publicKey,
            keys.kyberPreKey.signature,
        )
    }

    /** Crea un enlace de invitación de un solo uso. */
    fun createInvite(srv: String, qid: ByteArray, wtok: ByteArray, alias: String,
                     ttlSeconds: Long): Pair<Invite, ByteArray> {
        val keys = generatePreKeys()
        val lid = ByteArray(8).also { rng.nextBytes(it) }
        val invite = Invite(
            lid = lid,
            srv = srv,
            qid = qid,
            wtok = wtok,
            ik = store.getIdentityKeyPair().publicKey.serialize(),
            reg = store.getLocalRegistrationId(),
            dev = SignalStore.DEVICE_ID,
            spkId = keys.signedPreKeyId,
            spk = keys.signedPreKey.keyPair.publicKey.serialize(),
            spkSig = keys.signedPreKey.signature,
            kyId = keys.kyberPreKeyId,
            ky = keys.kyberPreKey.keyPair.publicKey.serialize(),
            kySig = keys.kyberPreKey.signature,
            opkId = keys.preKeyId,
            opk = keys.preKeyPair.publicKey.serialize(),
            alias = alias,
            exp = System.currentTimeMillis() / 1000 + ttlSeconds,
        )
        return invite to lid
    }

    /** Reconstruye un PreKeyBundle a partir de un enlace recibido. */
    fun bundleFromInvite(invite: Invite): PreKeyBundle = PreKeyBundle(
        invite.reg,
        invite.dev,
        invite.opkId,
        org.signal.libsignal.protocol.ecc.ECPublicKey(invite.opk),
        invite.spkId,
        org.signal.libsignal.protocol.ecc.ECPublicKey(invite.spk),
        invite.spkSig,
        org.signal.libsignal.protocol.IdentityKey(
            org.signal.libsignal.protocol.ecc.ECPublicKey(invite.ik)
        ),
        invite.kyId,
        org.signal.libsignal.protocol.kem.KEMPublicKey(invite.ky),
        invite.kySig,
    )
}
