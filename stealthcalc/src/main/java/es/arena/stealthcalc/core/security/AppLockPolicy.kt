/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Android-free core of the app-lock policy so the lock/unlock state machine can be covered by
 * fast JVM tests (see AppLockPolicyTest).  [AppLockManager] only supplies the monotonic Android
 * clock and the persistence around it.
 *
 * Semantics (the previous implementation kept a 5-minute "grace window" after every unlock that
 * silently defeated the «Inmediato» mode: the app stayed unlocked across background/foreground
 * cycles for up to five minutes):
 *
 *   * markUnlocked() clears any pending background event: the same foreground session never
 *     re-locks itself, including system dialogs (biometric prompt, SAF pickers…).
 *   * onBackground() stamps the moment the app left the foreground (idempotent for repeated
 *     onStop calls).
 *   * shouldLock(timeoutMs) is true exactly when the app has come back from the background
 *     after more than [timeoutMs] of absence.  «Inmediato» therefore locks on every return from
 *     the background, as the setting promises.
 */
package es.arena.stealthcalc.core.security

class AppLockPolicy(private val clock: () -> Long) {

    /** Timestamp of the moment the app left the foreground; -1 when no absence is pending. */
    private var backgroundedAt: Long = -1L

    /** Set by an explicit «lock now» request; the next foreground check must raise the lock. */
    private var forceLockRequested: Boolean = false

    fun markUnlocked() {
        backgroundedAt = -1L
        forceLockRequested = false
    }

    fun onBackground() {
        if (backgroundedAt < 0L) {
            backgroundedAt = clock()
        }
    }

    /** Explicit user request to lock immediately, regardless of the configured timeout. */
    fun forceLock() {
        forceLockRequested = true
    }

    /** @return true when the UI must show the lock screen before any content. */
    fun shouldLock(timeoutMs: Long): Boolean {
        if (forceLockRequested) return true
        val stamped = backgroundedAt
        if (stamped < 0L) return false
        val elapsed = clock() - stamped
        return elapsed >= if (timeoutMs < 0L) 0L else timeoutMs
    }

    /** Milliseconds of absence elapsed since the app left the foreground (0 if none pending). */
    fun elapsedBackgroundMs(): Long {
        val stamped = backgroundedAt
        return if (stamped < 0L) 0L else (clock() - stamped).coerceAtLeast(0L)
    }
}

/**
 * The throttling curves used by the app lock and the discreet access gate, extracted from the
 * Android-bound classes so the numbers can be pinned by tests.  Both classes keep their own
 * parameters but share the same shape.
 */
object LockoutBackoff {

    /** Delay applied after the n-th consecutive failure (n starts at 1). */
    fun cooldownMs(
        failures: Int,
        freeAttempts: Int,
        baseMs: Long,
        capMs: Long
    ): Long = when {
        failures < freeAttempts || failures < 0 -> 0L
        else -> minOf(capMs, baseMs * (1L shl (failures - freeAttempts).coerceIn(0, 20)))
    }
}
