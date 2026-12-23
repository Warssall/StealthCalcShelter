/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.core

import es.arena.stealthcalc.core.security.AppLockPolicy
import es.arena.stealthcalc.core.security.LockoutBackoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the app-lock state machine.
 *
 * Regression: the previous implementation kept a five-minute grace window after every unlock
 * (`unlockedUntil`), which silently defeated the «Inmediato» lock mode — the app stayed unlocked
 * across background/foreground cycles for up to five minutes after ANY unlock, whatever timeout
 * the user had configured.
 */
class AppLockPolicyTest {

    @Test
    fun immediateModeLocksOnEveryReturnFromBackground() {
        var now = 1_000L
        val policy = AppLockPolicy { now }
        assertFalse("a fresh session must not lock", policy.shouldLock(0L))
        now += 50_000L
        policy.onBackground()
        now += 1L // any absence, however short
        assertTrue("«Inmediato» must lock when returning from the background", policy.shouldLock(0L))
    }

    @Test
    fun timeoutModeHonoursTheThreshold() {
        var now = 0L
        val policy = AppLockPolicy { now }
        policy.onBackground()
        now += 14_999L
        assertFalse("14.999 s of absence must not lock a 15 s policy", policy.shouldLock(15_000L))
        now += 1L
        assertTrue("15 s of absence must lock a 15 s policy", policy.shouldLock(15_000L))
    }

    @Test
    fun unlockWhileInForegroundDoesNotRelock() {
        var now = 0L
        val policy = AppLockPolicy { now }
        policy.onBackground()
        now += 10_000L
        // The user unlocks (e.g. after the biometric prompt returns).
        policy.markUnlocked()
        now += 10_000L
        assertFalse("the same foreground session must never re-lock itself", policy.shouldLock(0L))
    }

    @Test
    fun markUnlockedClearsAPendingBackgroundEvent() {
        var now = 0L
        val policy = AppLockPolicy { now }
        policy.onBackground()
        policy.markUnlocked()
        now += 600_000L
        assertFalse(policy.shouldLock(0L))
    }

    @Test
    fun repeatedOnStopDoesNotExtendTheAbsence() {
        var now = 0L
        val policy = AppLockPolicy { now }
        policy.onBackground()
        now += 5_000L
        policy.onBackground() // a second onStop while already backgrounded (dialogs, etc.)
        now += 5_000L
        assertEquals("the absence must be measured from the FIRST stop", 10_000L, policy.elapsedBackgroundMs())
        assertTrue(policy.shouldLock(9_999L))
        assertFalse(policy.shouldLock(10_001L))
    }

    @Test
    fun forceLockAppliesImmediatelyWhateverTheTimeout() {
        var now = 0L
        val policy = AppLockPolicy { now }
        policy.markUnlocked()
        policy.forceLock()
        assertTrue("«Bloquear ahora» must raise the lock on the next check", policy.shouldLock(300_000L))
        policy.markUnlocked()
        assertFalse(policy.shouldLock(300_000L))
    }

    @Test
    fun lockNowAfterUnlockRequestsTheLockScreen() {
        var now = 0L
        val policy = AppLockPolicy { now }
        policy.markUnlocked()
        policy.forceLock()
        assertTrue(policy.shouldLock(0L))
    }

    // ------------------------------------------------------------------ backoff curve

    @Test
    fun backoffIsFreeUntilTheThreshold() {
        assertEquals(0L, LockoutBackoff.cooldownMs(failures = 1, freeAttempts = 5, baseMs = 30_000, capMs = 1_800_000))
        assertEquals(0L, LockoutBackoff.cooldownMs(failures = 4, freeAttempts = 5, baseMs = 30_000, capMs = 1_800_000))
    }

    @Test
    fun backoffDoublesAfterTheFreeAttempts() {
        val base = 30_000L
        assertEquals(base, LockoutBackoff.cooldownMs(5, 5, base, 1_800_000))
        assertEquals(2 * base, LockoutBackoff.cooldownMs(6, 5, base, 1_800_000))
        assertEquals(4 * base, LockoutBackoff.cooldownMs(7, 5, base, 1_800_000))
    }

    @Test
    fun backoffIsCapped() {
        assertEquals(
            1_800_000L,
            LockoutBackoff.cooldownMs(failures = 30, freeAttempts = 5, baseMs = 30_000, capMs = 1_800_000)
        )
    }
}
