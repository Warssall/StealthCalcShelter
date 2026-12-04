/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.security

import android.os.SystemClock

/**
 * Volatile in-memory session key holder for the unlocked Private Environment.
 *
 * Keys are never persisted in SharedPreferences, Bundles or Intent extras, and are zeroized
 * immediately upon lock, timeout or backgrounding.  The policy itself lives in the Android-free
 * [VaultSessionCore]; this object only supplies the monotonic clock ([SystemClock.elapsedRealtime]
 * cannot jump backwards when the user changes the wall clock) and keeps a single process-wide
 * instance.
 */
object VaultSessionManager {

    const val DEFAULT_INACTIVITY_TIMEOUT_MS = 120_000L // 2 minutes

    private var factory: () -> VaultSessionCore = { VaultSessionCore { SystemClock.elapsedRealtime() } }
    private var core: VaultSessionCore = factory()

    /** Replaces the clock (unit tests only). */
    fun setClockForTesting(provider: () -> Long) {
        factory = { VaultSessionCore(provider) }
        core = factory()
    }

    fun startSession(unwrappedDek: ByteArray) = core.startSession(unwrappedDek)

    fun touchInteraction() = core.touch()

    /**
     * Returns a defensive copy of the active DEK if the session is unlocked and has not expired.
     * Automatically wipes the session when the inactivity timeout has elapsed.
     */
    fun acquireDekOrNull(timeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS): ByteArray? =
        core.acquire(timeoutMs)

    fun isUnlocked(timeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS): Boolean =
        core.isUnlocked(timeoutMs)

    fun lockAndWipe() = core.lockAndWipe()
}
