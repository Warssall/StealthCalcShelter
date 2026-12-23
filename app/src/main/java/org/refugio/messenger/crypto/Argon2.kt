package org.refugio.messenger.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/** Argon2id (RFC 9106) vía BouncyCastle. Usado para derivar claves desde contraseñas. */
object Argon2 {
    fun derive(
        password: ByteArray,
        salt: ByteArray,
        mKib: Int = 65536,
        t: Int = 3,
        p: Int = 1,
    ): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(mKib)
            .withIterations(t)
            .withParallelism(p)
            .withSalt(salt)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(params)
        val out = ByteArray(32)
        gen.generateBytes(password, out)
        return out
    }
}
