/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware/OS-backed Master Key wrapper abstraction.
 * In production Android environments, [AndroidKeystoreMasterWrapper] stores a non-exportable
 * AES-256-GCM key inside the TEE/StrongBox-backed AndroidKeyStore (isolated per Linux UID /
 * Android Work Profile).
 */
interface MasterKeyWrapper {
    @Throws(GeneralSecurityException::class)
    fun wrap(plaintext: ByteArray, aad: ByteArray): ByteArray

    @Throws(GeneralSecurityException::class)
    fun unwrap(wrappedBlob: ByteArray, aad: ByteArray): ByteArray

    fun destroyMasterKey()
}

/**
 * [MasterKeyWrapper] that resolves the Android Keystore on first use instead of at construction.
 *
 * Some devices throw from `KeyStore.getInstance("AndroidKeyStore")` / `load(null)` during startup
 * (broken/upgrading TEE, corrupted keystore daemon).  Failing there would take the whole activity
 * down before the calculator is drawn, so the error is deferred to the moment a vault operation
 * actually needs the key: the calculator keeps working and the vault reports the failure itself.
 */
class LazyKeystoreWrapper(
    private val delegate: () -> MasterKeyWrapper = { AndroidKeystoreMasterWrapper() }
) : MasterKeyWrapper {

    private val real: MasterKeyWrapper by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { delegate() }

    override fun wrap(plaintext: ByteArray, aad: ByteArray): ByteArray = real.wrap(plaintext, aad)

    override fun unwrap(wrappedBlob: ByteArray, aad: ByteArray): ByteArray = real.unwrap(wrappedBlob, aad)

    override fun destroyMasterKey() {
        // Never force keystore initialisation just to delete a key that may not exist.
        runCatching { real.destroyMasterKey() }
    }
}

/**
 * Production implementation backed by AndroidKeyStore (isolated per UserHandle/Work Profile UID).
 */
class AndroidKeystoreMasterWrapper(
    private val keyAlias: String = DEFAULT_KEYSTORE_ALIAS
) : MasterKeyWrapper {

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            return existing.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun wrap(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plaintext)
        val iv = cipher.iv ?: throw GeneralSecurityException("Missing GCM IV from KeyStore")
        return packEnvelope(iv, ciphertext)
    }

    override fun unwrap(wrappedBlob: ByteArray, aad: ByteArray): ByteArray {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
            ?: throw GeneralSecurityException("Master key alias '$keyAlias' not found")
        val (iv, ciphertext) = unpackEnvelope(wrappedBlob)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            entry.secretKey,
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    override fun destroyMasterKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        } catch (_: Exception) {
            // Best-effort key deletion
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEYSTORE_ALIAS = "stealthcalc_vault_master_v1"
    }
}

/**
 * Software AES-256-GCM MasterKeyWrapper intended strictly for local JVM/Robolectric unit tests
 * where the hardware AndroidKeyStore provider is not registered.
 */
class EphemeralSoftwareMasterWrapper : MasterKeyWrapper {
    private var rawKey: ByteArray? = ByteArray(32).also { SecureRandom().nextBytes(it) }

    override fun wrap(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val keyBytes = rawKey ?: throw GeneralSecurityException("Master key destroyed")
        return VaultCryptoEngine.aesGcmEncrypt(keyBytes, plaintext, aad)
    }

    override fun unwrap(wrappedBlob: ByteArray, aad: ByteArray): ByteArray {
        val keyBytes = rawKey ?: throw GeneralSecurityException("Master key destroyed")
        return VaultCryptoEngine.aesGcmDecrypt(keyBytes, wrappedBlob, aad)
    }

    override fun destroyMasterKey() {
        rawKey?.fill(0)
        rawKey = null
    }
}

/**
 * Dual-Layer Envelope Encryption Engine:
 * - User Knowledge Factor: PBKDF2WithHmacSHA256 (210,000 iterations, 256-bit random salt)
 *   domain-separated via HMAC-SHA256 into `authVerifier` and `userKek`.
 * - Device/Profile Factor: Non-exportable AndroidKeyStore 256-bit AES-GCM key.
 * - Data Encryption Key (DEK): Random 256-bit key wrapped by `userKek` AND `MasterKeyWrapper`.
 * - Per-record / per-blob encryption: AES-256-GCM with 96-bit random IV and context-bound AAD.
 */
class VaultCryptoEngine(
    private val masterKeyWrapper: MasterKeyWrapper,
    private val pbkdf2Iterations: Int = DEFAULT_PBKDF2_ITERATIONS
) {
    private val secureRandom = SecureRandom()

    data class ProvisionedEnvelope(
        val serializedHeader: ByteArray,
        val unwrappedDek: ByteArray
    )

    /**
     * Provisions a brand-new encrypted vault envelope for [passcode], returning the KeyStore-wrapped
     * header bytes (to persist on disk) and a fresh copy of the 256-bit DEK for the active session.
     */
    fun createVaultEnvelope(passcode: CharArray): ProvisionedEnvelope {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val dek = ByteArray(DEK_BYTES).also { secureRandom.nextBytes(it) }
        return try {
            val serialized = buildSerializedHeader(passcode, salt, dek)
            ProvisionedEnvelope(
                serializedHeader = serialized,
                unwrappedDek = dek.copyOf()
            )
        } finally {
            wipeBytes(dek)
        }
    }

    /**
     * Rotates the user's secret trigger passcode by re-wrapping the existing [currentDek] with a
     * newly generated salt and PBKDF2 key, without needing to re-encrypt stored blobs.
     */
    fun rotatePasscode(currentDek: ByteArray, newPasscode: CharArray): ByteArray {
        require(currentDek.size == DEK_BYTES) { "Invalid DEK size" }
        val newSalt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        return buildSerializedHeader(newPasscode, newSalt, currentDek)
    }

    /**
     * Verifies [candidatePasscode] in constant time and unwraps the 256-bit DEK if valid.
     * Returns `null` if authentication fails, without throwing timing-distinguishable exceptions
     * on wrong passcodes.
     */
    fun unlockVaultEnvelope(
        serializedHeader: ByteArray,
        candidatePasscode: CharArray
    ): ByteArray? {
        val rawHeader = try {
            masterKeyWrapper.unwrap(serializedHeader, AAD_VAULT_HEADER)
        } catch (_: GeneralSecurityException) {
            return null
        }

        var masterDerived: ByteArray? = null
        var computedVerifier: ByteArray? = null
        var userKek: ByteArray? = null
        return try {
            val input = DataInputStream(ByteArrayInputStream(rawHeader))
            val version = input.readByte().toInt()
            if (version != HEADER_FORMAT_V1) return null
            val iterations = input.readInt()
            if (iterations < MIN_ALLOWED_ITERATIONS || iterations > MAX_ALLOWED_ITERATIONS) return null

            val salt = ByteArray(SALT_BYTES)
            input.readFully(salt)
            val storedVerifier = ByteArray(HMAC_BYTES)
            input.readFully(storedVerifier)
            val wrappedDekLen = input.readInt()
            if (wrappedDekLen <= 0 || wrappedDekLen > 4096) return null
            val userWrappedDek = ByteArray(wrappedDekLen)
            input.readFully(userWrappedDek)

            masterDerived = derivePbkdf2(candidatePasscode, salt, iterations)
            computedVerifier = hmacSha256(masterDerived, DOMAIN_AUTH_VERIFIER)

            // Constant-time comparison of authentication verifier
            if (!MessageDigest.isEqual(computedVerifier, storedVerifier)) {
                return null
            }

            userKek = hmacSha256(masterDerived, DOMAIN_USER_KEK)
            aesGcmDecrypt(userKek, userWrappedDek, AAD_DEK_USER_WRAP)
        } catch (_: Exception) {
            null
        } finally {
            wipeBytes(rawHeader, masterDerived, computedVerifier, userKek)
        }
    }

    fun encryptPayload(dek: ByteArray, plaintext: ByteArray, aadContext: String): ByteArray {
        require(dek.size == DEK_BYTES) { "Invalid DEK length" }
        return aesGcmEncrypt(
            keyBytes = dek,
            plaintext = plaintext,
            aad = aadContext.toByteArray(StandardCharsets.UTF_8),
            random = secureRandom
        )
    }

    fun decryptPayload(dek: ByteArray, ciphertextBlob: ByteArray, aadContext: String): ByteArray {
        require(dek.size == DEK_BYTES) { "Invalid DEK length" }
        return aesGcmDecrypt(
            keyBytes = dek,
            envelope = ciphertextBlob,
            aad = aadContext.toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun destroyMasterKey() {
        masterKeyWrapper.destroyMasterKey()
    }

    private fun buildSerializedHeader(
        passcode: CharArray,
        salt: ByteArray,
        dek: ByteArray
    ): ByteArray {
        var masterDerived: ByteArray? = null
        var authVerifier: ByteArray? = null
        var userKek: ByteArray? = null
        var plainHeaderBytes: ByteArray? = null
        return try {
            masterDerived = derivePbkdf2(passcode, salt, pbkdf2Iterations)
            authVerifier = hmacSha256(masterDerived, DOMAIN_AUTH_VERIFIER)
            userKek = hmacSha256(masterDerived, DOMAIN_USER_KEK)
            val userWrappedDek = aesGcmEncrypt(userKek, dek, AAD_DEK_USER_WRAP, secureRandom)

            val baos = ByteArrayOutputStream()
            DataOutputStream(baos).use { out ->
                out.writeByte(HEADER_FORMAT_V1)
                out.writeInt(pbkdf2Iterations)
                out.write(salt)
                out.write(authVerifier)
                out.writeInt(userWrappedDek.size)
                out.write(userWrappedDek)
            }
            plainHeaderBytes = baos.toByteArray()
            masterKeyWrapper.wrap(plainHeaderBytes, AAD_VAULT_HEADER)
        } finally {
            wipeBytes(masterDerived, authVerifier, userKek, plainHeaderBytes)
        }
    }

    private fun derivePbkdf2(passcode: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passcode, salt, iterations, 256)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun hmacSha256(key: ByteArray, domain: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(key, "HmacSHA256")
        mac.init(keySpec)
        return mac.doFinal(domain)
    }

    companion object {
        const val DEFAULT_PBKDF2_ITERATIONS = 210_000
        private const val MIN_ALLOWED_ITERATIONS = 10_000
        private const val MAX_ALLOWED_ITERATIONS = 2_000_000
        private const val HEADER_FORMAT_V1 = 1
        private const val SALT_BYTES = 32
        private const val DEK_BYTES = 32
        private const val HMAC_BYTES = 32

        private val DOMAIN_AUTH_VERIFIER =
            "STEALTHCALC_AUTH_VERIFIER_V1".toByteArray(StandardCharsets.UTF_8)
        private val DOMAIN_USER_KEK =
            "STEALTHCALC_USER_KEK_V1".toByteArray(StandardCharsets.UTF_8)
        private val AAD_VAULT_HEADER =
            "STEALTHCALC_VAULT_HEADER_V1".toByteArray(StandardCharsets.UTF_8)
        private val AAD_DEK_USER_WRAP =
            "STEALTHCALC_DEK_USER_WRAP_V1".toByteArray(StandardCharsets.UTF_8)

        fun aesGcmEncrypt(
            keyBytes: ByteArray,
            plaintext: ByteArray,
            aad: ByteArray,
            random: SecureRandom = SecureRandom()
        ): ByteArray {
            val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            val keySpec = SecretKeySpec(keyBytes, "AES")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            val ciphertext = cipher.doFinal(plaintext)
            return packEnvelope(iv, ciphertext)
        }

        fun aesGcmDecrypt(
            keyBytes: ByteArray,
            envelope: ByteArray,
            aad: ByteArray
        ): ByteArray {
            val (iv, ciphertext) = unpackEnvelope(envelope)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            val keySpec = SecretKeySpec(keyBytes, "AES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            return cipher.doFinal(ciphertext)
        }

        fun sha256Hex(data: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(data)
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        }

        fun wipeBytes(vararg buffers: ByteArray?) {
            for (buf in buffers) {
                buf?.fill(0)
            }
        }

        fun wipeChars(chars: CharArray?) {
            chars?.fill('\u0000')
        }

        fun charsToUtf8Bytes(chars: CharArray): ByteArray {
            val byteBuffer: ByteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars))
            val bytes = ByteArray(byteBuffer.remaining())
            byteBuffer.get(bytes)
            if (byteBuffer.hasArray()) {
                byteBuffer.array().fill(0)
            }
            return bytes
        }
    }
}

private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_IV_BYTES = 12
private const val GCM_TAG_BITS = 128
private const val ENVELOPE_VERSION_1: Byte = 1

private fun packEnvelope(iv: ByteArray, ciphertext: ByteArray): ByteArray {
    if (iv.isEmpty() || iv.size > 32) {
        throw GeneralSecurityException("Invalid IV length: ${iv.size}")
    }
    val out = ByteArray(2 + iv.size + ciphertext.size)
    out[0] = ENVELOPE_VERSION_1
    out[1] = iv.size.toByte()
    System.arraycopy(iv, 0, out, 2, iv.size)
    System.arraycopy(ciphertext, 0, out, 2 + iv.size, ciphertext.size)
    return out
}

private fun unpackEnvelope(blob: ByteArray): Pair<ByteArray, ByteArray> {
    if (blob.size < 2 + 12 + 16) {
        throw GeneralSecurityException("Truncated AES-GCM envelope")
    }
    if (blob[0] != ENVELOPE_VERSION_1) {
        throw GeneralSecurityException("Unsupported envelope version: ${blob[0]}")
    }
    val ivLen = blob[1].toInt() and 0xFF
    if (ivLen < 12 || ivLen > 32 || blob.size < 2 + ivLen + 16) {
        throw GeneralSecurityException("Invalid IV length in envelope")
    }
    val iv = blob.copyOfRange(2, 2 + ivLen)
    val ciphertext = blob.copyOfRange(2 + ivLen, blob.size)
    return iv to ciphertext
}
