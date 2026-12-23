/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Application-wide privacy lock.
 *
 * Threat model (what this protects against)
 * -----------------------------------------
 * * Someone picking up the unlocked phone and opening the calculator to reach the private
 *   environment through the computed access sequence.
 * * The private environment being read from memory after the app went to the background.
 *
 * Guarantees
 * ----------
 * * Optional PIN (4–12 digits) stored only as a salted PBKDF2-HMAC-SHA256 verifier; the PIN
 *   itself is never persisted.  The record is additionally sealed with an Android Keystore
 *   AES-256-GCM master key when available (falls back to the salted verifier alone on emulators
 *   without a secure keystore).
 * * Optional biometric unlock through the platform BiometricPrompt (no third-party dependency).
 * * Configurable "lock after" timeout: immediately, 15 s, 30 s, 1 min, 5 min.
 * * Constant-time verifier comparison and exponential back-off after repeated failures.
 * * [VaultSessionManager] keys are wiped whenever the app is locked.
 */
package es.arena.stealthcalc.core.security

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Base64
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executor
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class AppLockManager(private val context: Context) {

    enum class LockMode(val id: String, val label: String, val timeoutMs: Long) {
        IMMEDIATE("immediate", "Inmediato", 0L),
        FIFTEEN_SECONDS("15s", "15 segundos", 15_000L),
        THIRTY_SECONDS("30s", "30 segundos", 30_000L),
        ONE_MINUTE("1m", "1 minuto", 60_000L),
        FIVE_MINUTES("5m", "5 minutos", 300_000L);

        companion object {
            fun from(id: String?): LockMode = entries.firstOrNull { it.id == id } ?: IMMEDIATE
        }
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val pinFile: File get() = File(context.filesDir, "security/app_lock.bin")
    private val random = SecureRandom()
    private val policy = AppLockPolicy { SystemClock.elapsedRealtime() }

    /** Monotonic (per-process) floor for the failure cooldown; see [remainingCooldownMs]. */
    private var monotonicCooldownUntil: Long = 0L
    private val lock = Any()

    var mode: LockMode
        get() = LockMode.from(prefs.getString(KEY_MODE, LockMode.IMMEDIATE.id))
        set(value) = prefs.edit().putString(KEY_MODE, value.id).apply()

    var biometricEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC, false) && canUseBiometrics()
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC, value).apply()

    val hasPin: Boolean get() = pinFile.exists() && pinFile.length() > 0L

    val isLockEnabled: Boolean get() = hasPin

    // ------------------------------------------------------------------ PIN lifecycle

    @Throws(IllegalArgumentException::class)
    fun setPin(pin: CharArray) {
        try {
            require(pin.size in MIN_PIN..MAX_PIN) { "El PIN debe tener entre $MIN_PIN y $MAX_PIN dígitos" }
            require(pin.all { it in '0'..'9' }) { "El PIN solo admite dígitos" }
            val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
            val verifier = derive(pin, salt)
            try {
                prefs.edit().putInt(KEY_PIN_LENGTH, pin.size).apply()
                // payload = [FORMAT_V1 | salt | verifier]
                val payload = ByteArray(1 + salt.size + verifier.size)
                payload[0] = FORMAT_V1
                System.arraycopy(salt, 0, payload, 1, salt.size)
                System.arraycopy(verifier, 0, payload, 1 + salt.size, verifier.size)
                val sealed = try {
                    AndroidKeystoreMasterWrapper().wrap(payload, AAD)
                } catch (_: Exception) {
                    null
                }
                if (sealed != null) {
                    // FORMAT_V2_SEALED: el registro en disco contiene SOLO el marcador. La sal y el
                    // verificador viven exclusivamente dentro del blob sellado por el Keystore, de
                    // modo que el disco no revela material verificable del PIN. Si el Keystore se
                    // pierde, el registro deja de verificarse (fail-closed), igual que la bóveda.
                    pinFile.parentFile?.mkdirs()
                    writeAtomically(File(pinFile.parentFile, "app_lock.sealed"), sealed)
                    writeAtomically(pinFile, byteArrayOf(FORMAT_V2_SEALED))
                } else {
                    // Sin Keystore (emuladores con TEE roto): verificador con sal, como antes.
                    writeAtomically(pinFile, payload)
                }
                resetFailures()
                markUnlocked()
            } finally {
                salt.fill(0)
                verifier.fill(0)
            }
        } finally {
            pin.fill('\u0000')
        }
    }

    fun clearPin() {
        prefs.edit().remove(KEY_PIN_LENGTH).apply()
        pinFile.delete()
        File(pinFile.parentFile, "app_lock.sealed").delete()
        prefs.edit().remove(KEY_FAILURES).remove(KEY_COOLDOWN).remove(KEY_BIOMETRIC).apply()
        markUnlocked()
    }

    /**
     * Number of digits of the configured PIN (0 when none is stored). Only the length is exposed;
     * the verifier itself never leaves the encrypted record.
     */
    fun pinLength(): Int = try {
        val record = readRecord() ?: return 0
        if (record.size < 1) 0 else prefs.getInt(KEY_PIN_LENGTH, 0)
    } catch (_: Exception) {
        0
    }

    fun verifyPin(pin: CharArray): Boolean {
        if (remainingCooldownMs() > 0L) return false
        val record = readRecord() ?: return false
        val salt = ByteArray(SALT_BYTES)
        val verifier = ByteArray(VERIFIER_BYTES)
        try {
            System.arraycopy(record, 0, salt, 0, salt.size)
            System.arraycopy(record, salt.size, verifier, 0, verifier.size)
            val candidate = derive(pin, salt)
            val ok = MessageDigest.isEqual(candidate, verifier)
            candidate.fill(0)
            if (ok) {
                resetFailures()
                markUnlocked()
            } else {
                recordFailure()
            }
            return ok
        } finally {
            salt.fill(0)
            verifier.fill(0)
        }
    }

    // ------------------------------------------------------------------ lock state

    fun onEnterBackground() {
        policy.onBackground()
        VaultSessionManager.lockAndWipe()
    }

    /** @return true when the UI must show the lock screen before showing any content. */
    fun shouldLockOnForeground(): Boolean {
        if (!isLockEnabled) return false
        return policy.shouldLock(mode.timeoutMs)
    }

    fun markUnlocked() {
        policy.markUnlocked()
    }

    fun lockNow() {
        policy.forceLock()
        VaultSessionManager.lockAndWipe()
    }

    val failureCooldownUntil: Long get() = prefs.getLong(KEY_COOLDOWN, 0L)

    /**
     * Milliseconds left in the current lockout (0 when the user may retry immediately).
     *
     * The persisted component is wall-clock based and survives reboots; the in-memory component is
     * monotonic ([SystemClock.elapsedRealtime]) so moving the system clock forward cannot shorten
     * an in-flight lockout.  Both must elapse before a retry is accepted.
     */
    fun remainingCooldownMs(): Long {
        val wallLeft = failureCooldownUntil - System.currentTimeMillis()
        val monotonicLeft = monotonicCooldownUntil - SystemClock.elapsedRealtime()
        return maxOf(wallLeft, monotonicLeft, 0L)
    }

    private fun readRecord(): ByteArray? {
        return try {
            val raw = pinFile.readBytes()
            if (raw.isEmpty()) return null
            when (raw[0]) {
                FORMAT_V1 -> raw.copyOfRange(1, raw.size)
                FORMAT_V2_SEALED -> {
                    val sealed = File(pinFile.parentFile, "app_lock.sealed")
                    if (!sealed.exists()) return null
                    val plain = AndroidKeystoreMasterWrapper().unwrap(sealed.readBytes(), AAD)
                    // payload = [salt|verifier] in the sealed blob
                    plain.copyOfRange(1, plain.size).also { plain.fill(0) }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun recordFailure() {
        val failures = prefs.getInt(KEY_FAILURES, 0) + 1
        val delayMs = LockoutBackoff.cooldownMs(
            failures = failures,
            freeAttempts = FREE_ATTEMPTS,
            baseMs = 30_000L,
            capMs = MAX_COOLDOWN_MS
        )
        if (delayMs > 0L) {
            monotonicCooldownUntil = SystemClock.elapsedRealtime() + delayMs
        } else {
            monotonicCooldownUntil = 0L
        }
        prefs.edit()
            .putInt(KEY_FAILURES, failures)
            .putLong(KEY_COOLDOWN, if (delayMs > 0) System.currentTimeMillis() + delayMs else 0L)
            .apply()
    }

    private fun resetFailures() {
        monotonicCooldownUntil = 0L
        prefs.edit().remove(KEY_FAILURES).remove(KEY_COOLDOWN).apply()
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun derive(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, PBKDF2_ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // ------------------------------------------------------------------ biometrics

    fun canUseBiometrics(): Boolean {
        // BiometricManager exists from API 29; below that there is no capability query at all.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val bm = context.getSystemService(BiometricManager::class.java) ?: return false
            when {
                // Authenticators and canAuthenticate(int) only exist from API 30; referencing them
                // on Android 10 (API 29) used to crash with NoSuchFieldError the moment the
                // settings screen (or the lock screen) evaluated this property.
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                        BiometricManager.BIOMETRIC_SUCCESS
                else ->
                    @Suppress("DEPRECATION")
                    bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
            }
        } catch (_: Throwable) {
            // Broken OEM biometric stacks must degrade to PIN-only, never crash.
            false
        }
    }

    /**
     * Shows the platform biometric prompt.
     *
     * API notes:
     *  * [BiometricPrompt] exists from API 28, but the authenticator constants only from API 30.
     *  * `setNegativeButton` must not be combined with [BiometricManager.Authenticators.DEVICE_CREDENTIAL]
     *    (the platform throws at build time), hence the two branches below.
     */
    fun authenticateWithBiometrics(
        activityContext: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onFailure("Biometría no disponible")
            return
        }
        val executor: Executor = context.mainExecutor
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                markUnlocked()
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                onFailure(errString?.toString() ?: "Autenticación cancelada")
            }
        }
        val allowDeviceCredential = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            (context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true)
        val builder = BiometricPrompt.Builder(activityContext)
            .setTitle(title)
            .setSubtitle(subtitle)
        if (allowDeviceCredential) {
            // Device credential allowed: the platform forbids a custom negative button here.
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            builder.setNegativeButton("Cancelar", executor) { _, _ -> onFailure("Cancelado") }
        }
        val prompt = builder.build()
        prompt.authenticate(CancellationSignal(), executor, callback)
    }

    companion object {
        private const val PREFS = "app_lock_prefs"
        private const val KEY_MODE = "lock_mode"
        private const val KEY_BIOMETRIC = "biometric"
        private const val KEY_FAILURES = "failures"
        private const val KEY_COOLDOWN = "cooldown"
        private const val KEY_PIN_LENGTH = "pin_length"
        private const val SALT_BYTES = 16
        private const val VERIFIER_BYTES = 32
        private const val PBKDF2_ITERATIONS = 120_000
        private const val MIN_PIN = 4
        private const val MAX_PIN = 12
        private const val FREE_ATTEMPTS = 5
        private const val MAX_COOLDOWN_MS = 30L * 60_000L
        private const val FORMAT_V1: Byte = 1
        private const val FORMAT_V2_SEALED: Byte = 2
        private val AAD = "STEALTHCALC_APP_LOCK_V1".toByteArray()
    }
}
