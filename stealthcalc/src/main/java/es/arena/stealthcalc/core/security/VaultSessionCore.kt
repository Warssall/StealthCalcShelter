/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Pure-JVM session policy: holds the DEK, applies the inactivity window and wipes everything on
 * lock.  Keeping it free of Android imports lets the security-critical logic be covered by fast
 * unit tests (see `app/src/test/.../GateAndVaultSessionTest`), while [VaultSessionManager] only
 * adds the monotonic Android clock.
 */
package es.arena.stealthcalc.core.security

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class VaultSessionCore(private val clock: () -> Long) {

    private val lock = ReentrantLock()
    private var activeDek: ByteArray? = null
    private var lastInteractionMs: Long = 0L

    fun startSession(dek: ByteArray) = lock.withLock {
        wipe(activeDek)
        activeDek = dek.copyOf()
        lastInteractionMs = clock()
    }

    fun touch() = lock.withLock {
        if (activeDek != null) lastInteractionMs = clock()
    }

    fun acquire(timeoutMs: Long): ByteArray? = lock.withLock {
        val dek = activeDek ?: return null
        val elapsed = clock() - lastInteractionMs
        if (elapsed > timeoutMs) {
            wipe(activeDek)
            activeDek = null
            return null
        }
        lastInteractionMs = clock()
        dek.copyOf()
    }

    fun isUnlocked(timeoutMs: Long): Boolean {
        val copy = acquire(timeoutMs) ?: return false
        wipe(copy)
        return true
    }

    fun lockAndWipe() = lock.withLock {
        wipe(activeDek)
        activeDek = null
        lastInteractionMs = 0L
    }

    private fun wipe(bytes: ByteArray?) {
        if (bytes == null) return
        VaultCryptoEngine.wipeBytes(bytes)
    }
}
