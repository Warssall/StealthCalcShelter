/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.security

import android.content.Context
import java.io.File

/**
 * Discreet access gate triggered exclusively when '=' is pressed on an operator-less numeric
 * sequence in [es.arena.stealthcalc.Calculator2].
 *
 * Security & Stealth Guarantees:
 * 1. Zero UI hints: Invalid sequences, unprovisioned inputs (other than the one-time bootstrap
 *    sequence `0.0000`), and rate-limited attempts silently return [GateOutcome.Ignore],
 *    preserving 100% standard AOSP Calculator behavior.
 * 2. One-Time Bootstrap Deactivation: Once the user provisions a custom trigger sequence,
 *    `0.0000` is permanently disabled.
 * 3. Silent Exponential Backoff: Protects against automated UI/ADB brute-force attempts without
 *    exposing a visible lockout banner.
 */
class DiscreetAccessGate(
    private val context: Context,
    private val cryptoEngine: VaultCryptoEngine = VaultCryptoEngine(AndroidKeystoreMasterWrapper()),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    // Monotonic clock so moving the wall clock cannot shorten an in-flight lockout (the wall-clock
    // component still persists across process restarts; this one only lives in memory).
    private val elapsedMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {

    sealed class GateOutcome {
        data object Ignore : GateOutcome()
        data object OpenFirstTimeSetup : GateOutcome()
        data object UnlockedVault : GateOutcome()
    }

    private val vaultDir: File
        get() = File(context.filesDir, VAULT_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    val headerFile: File
        get() = File(vaultDir, HEADER_FILE_NAME)

    private val rateLimitPrefs by lazy {
        context.getSharedPreferences(PREFS_GATE_STATE, Context.MODE_PRIVATE)
    }

    /** In-memory monotonic floor; see [recordFailedAttempt]. */
    private var monotonicCooldownUntil: Long = 0L

    fun isVaultProvisioned(): Boolean = headerFile.exists() && headerFile.length() > 0L

    /**
     * Evaluates the raw formula displayed in the calculator when '=' is pressed on a non-operator
     * sequence.
     */
    fun evaluateEqualsTrigger(rawFormulaText: CharSequence): GateOutcome {
        val canonical = normalizeSequence(rawFormulaText) ?: return GateOutcome.Ignore

        if (!isVaultProvisioned()) {
            return if (canonical == BOOTSTRAP_SEQUENCE) {
                GateOutcome.OpenFirstTimeSetup
            } else {
                GateOutcome.Ignore
            }
        }

        // Vault is provisioned: bootstrap sequence is permanently inert.
        val now = clockMs()
        val cooldownUntil = rateLimitPrefs.getLong(KEY_COOLDOWN_UNTIL_MS, 0L)
        if (now < cooldownUntil || elapsedMs() < monotonicCooldownUntil) {
            return GateOutcome.Ignore
        }

        if (!isValidUserSequenceFormat(canonical)) {
            return GateOutcome.Ignore
        }

        val headerBytes = try {
            headerFile.readBytes()
        } catch (_: Exception) {
            return GateOutcome.Ignore
        }

        val candidateChars = canonical.toCharArray()
        val unwrappedDek = try {
            cryptoEngine.unlockVaultEnvelope(headerBytes, candidateChars)
        } finally {
            VaultCryptoEngine.wipeChars(candidateChars)
        }

        return if (unwrappedDek != null) {
            resetFailedAttempts()
            VaultSessionManager.startSession(unwrappedDek)
            VaultCryptoEngine.wipeBytes(unwrappedDek)
            GateOutcome.UnlockedVault
        } else {
            recordFailedAttempt(now)
            GateOutcome.Ignore
        }
    }

    /**
     * Provisions the vault for the first time with [newRawCode], starting an unlocked session.
     */
    @Throws(IllegalArgumentException::class)
    fun provisionInitialCode(newRawCode: String) {
        val canonical = normalizeSequence(newRawCode)
            ?: throw IllegalArgumentException("Secuencia inválida: use dígitos (y opcionalmente un punto decimal).")
        require(canonical != BOOTSTRAP_SEQUENCE) {
            "Por seguridad, no puede reutilizar la secuencia inicial 0.0000."
        }
        require(isValidUserSequenceFormat(canonical)) {
            "La secuencia secreta debe tener entre $MIN_CODE_LENGTH y $MAX_CODE_LENGTH caracteres y al menos 4 dígitos."
        }

        val chars = canonical.toCharArray()
        try {
            val provisioned = cryptoEngine.createVaultEnvelope(chars)
            writeAtomically(headerFile, provisioned.serializedHeader)
            resetFailedAttempts()
            VaultSessionManager.startSession(provisioned.unwrappedDek)
            VaultCryptoEngine.wipeBytes(provisioned.unwrappedDek)
        } finally {
            VaultCryptoEngine.wipeChars(chars)
        }
    }

    /**
     * Rotates the secret trigger sequence while an active session is unlocked.
     */
    @Throws(IllegalArgumentException::class, IllegalStateException::class)
    fun rotateCode(newRawCode: String) {
        val canonical = normalizeSequence(newRawCode)
            ?: throw IllegalArgumentException("Secuencia inválida.")
        require(canonical != BOOTSTRAP_SEQUENCE) {
            "No puede utilizar la secuencia de arranque 0.0000."
        }
        require(isValidUserSequenceFormat(canonical)) {
            "La secuencia secreta debe tener entre $MIN_CODE_LENGTH y $MAX_CODE_LENGTH caracteres."
        }

        val dek = VaultSessionManager.acquireDekOrNull()
            ?: throw IllegalStateException("La sesión privada ha expirado.")
        val chars = canonical.toCharArray()
        try {
            val newHeader = cryptoEngine.rotatePasscode(dek, chars)
            writeAtomically(headerFile, newHeader)
            resetFailedAttempts()
        } finally {
            VaultCryptoEngine.wipeBytes(dek)
            VaultCryptoEngine.wipeChars(chars)
        }
    }

    /**
     * Cryptographically erases the vault: wipes active RAM session, destroys the AndroidKeyStore
     * master key, overwrites and deletes all encrypted files inside `vault_store`.
     */
    fun destroyVaultCompletely() {
        VaultSessionManager.lockAndWipe()
        cryptoEngine.destroyMasterKey()
        shredDirectory(vaultDir)
        rateLimitPrefs.edit().clear().commit()
    }

    private fun recordFailedAttempt(nowMs: Long) {
        val failures = rateLimitPrefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val cooldownMs = when {
            failures < FREE_ATTEMPTS_THRESHOLD -> 0L
            failures == FREE_ATTEMPTS_THRESHOLD -> 5_000L
            failures == FREE_ATTEMPTS_THRESHOLD + 1 -> 15_000L
            failures == FREE_ATTEMPTS_THRESHOLD + 2 -> 60_000L
            else -> 300_000L
        }
        monotonicCooldownUntil = if (cooldownMs > 0L) elapsedMs() + cooldownMs else 0L
        rateLimitPrefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, failures)
            .putLong(KEY_COOLDOWN_UNTIL_MS, if (cooldownMs > 0L) nowMs + cooldownMs else 0L)
            .apply()
    }

    private fun resetFailedAttempts() {
        monotonicCooldownUntil = 0L
        rateLimitPrefs.edit()
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_COOLDOWN_UNTIL_MS)
            .apply()
    }

    companion object {
        const val BOOTSTRAP_SEQUENCE = "0.0000"
        const val VAULT_DIR_NAME = "vault_store"
        private const val HEADER_FILE_NAME = "vault_header.bin"
        private const val PREFS_GATE_STATE = "calc_gate_state"
        private const val KEY_FAILED_ATTEMPTS = "failed_count"
        private const val KEY_COOLDOWN_UNTIL_MS = "cooldown_until"
        private const val FREE_ATTEMPTS_THRESHOLD = 5
        const val MIN_CODE_LENGTH = 6
        const val MAX_CODE_LENGTH = 32

        /**
         * Canonicalizes localized numeric calculator strings (e.g. "0,0000" -> "0.0000") and
         * rejects strings containing mathematical operators, spaces, or non-numeric characters.
         */
        fun normalizeSequence(raw: CharSequence): String? {
            if (raw.isEmpty() || raw.length > 64) return null
            val sb = StringBuilder(raw.length)
            var dotCount = 0
            for (ch in raw) {
                when {
                    ch in '0'..'9' -> sb.append(ch)
                    ch.isDigit() -> sb.append(Character.digit(ch, 10))
                    ch == '.' || ch == ',' || ch == '\u066B' -> {
                        dotCount++
                        if (dotCount > 1) return null
                        sb.append('.')
                    }
                    // Ignore grouping separators if present, reject everything else
                    ch == '\u00A0' -> continue
                    else -> return null
                }
            }
            return if (sb.isEmpty()) null else sb.toString()
        }

        fun isValidUserSequenceFormat(canonical: String): Boolean {
            if (canonical.length !in MIN_CODE_LENGTH..MAX_CODE_LENGTH) return false
            if (canonical.count { it == '.' } > 1) return false
            val digitCount = canonical.count { it in '0'..'9' }
            return digitCount >= 6
        }

        internal fun writeAtomically(target: File, bytes: ByteArray) {
            val parent = target.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.outputStream().use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }

        internal fun shredFile(file: File) {
            if (!file.exists() || !file.isFile) return
            try {
                val len = file.length().coerceAtMost(1024 * 1024L).toInt()
                if (len > 0) {
                    val zeros = ByteArray(len)
                    file.outputStream().use { out ->
                        out.write(zeros)
                        out.fd.sync()
                    }
                }
            } catch (_: Exception) {
                // Best-effort overwrite on flash/FBE filesystem before unlink
            } finally {
                file.delete()
            }
        }

        internal fun shredDirectory(dir: File) {
            if (!dir.exists()) return
            dir.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    shredDirectory(child)
                } else {
                    shredFile(child)
                }
            }
            dir.delete()
        }
    }
}
