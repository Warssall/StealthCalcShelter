/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.security

import android.os.SystemClock

/**
 * Volatile in-memory session key holder for the unlocked Private Environment.
 * Keys are never persisted in SharedPreferences, Bundles, or Intent extras, and are zeroized
 * immediately upon lock, timeout, or backgrounding.
 */
object VaultSessionManager {

    const val DEFAULT_INACTIVITY_TIMEOUT_MS = 120_000L // 2 minutes

    private val lock = Any()
    private var activeDek: ByteArray? = null
    private var lastInteractionRealtimeMs: Long = 0L
    private var clockProvider: () -> Long = { SystemClock.elapsedRealtime() }

    fun setClockForTesting(provider: () -> Long) {
        synchronized(lock) {
            clockProvider = provider
        }
    }

    fun startSession(unwrappedDek: ByteArray) {
        synchronized(lock) {
            VaultCryptoEngine.wipeBytes(activeDek)
            activeDek = unwrappedDek.copyOf()
            lastInteractionRealtimeMs = clockProvider()
        }
    }

    fun touchInteraction() {
        synchronized(lock) {
            if (activeDek != null) {
                lastInteractionRealtimeMs = clockProvider()
            }
        }
    }

    /**
     * Returns a defensive copy of the active DEK if the session is unlocked and has not expired.
     * Automatically wipes the session if the inactivity timeout has elapsed.
     */
    fun acquireDekOrNull(timeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS): ByteArray? {
        synchronized(lock) {
            val dek = activeDek ?: return null
            val elapsed = clockProvider() - lastInteractionRealtimeMs
            if (elapsed > timeoutMs) {
                VaultCryptoEngine.wipeBytes(activeDek)
                activeDek = null
                return null
            }
            lastInteractionRealtimeMs = clockProvider()
            return dek.copyOf()
        }
    }

    fun isUnlocked(timeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS): Boolean {
        val copy = acquireDekOrNull(timeoutMs) ?: return false
        VaultCryptoEngine.wipeBytes(copy)
        return true
    }

    fun lockAndWipe() {
        synchronized(lock) {
            VaultCryptoEngine.wipeBytes(activeDek)
            activeDek = null
            lastInteractionRealtimeMs = 0L
        }
    }
}
