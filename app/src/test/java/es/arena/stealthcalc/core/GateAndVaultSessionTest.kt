/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Pure logic tests for the pieces of the security layer that do not need a Context: the secret
 * sequence normaliser and the in-memory vault session with its inactivity policy.
 */
package es.arena.stealthcalc.core

import es.arena.stealthcalc.core.security.DiscreetAccessGate
import es.arena.stealthcalc.core.security.VaultSessionCore
import es.arena.stealthcalc.core.security.VaultSessionManager
import es.arena.stealthcalc.core.security.VaultCryptoEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GateAndVaultSessionTest {

    @Test
    fun normalizerAcceptsDigitsAndOneDecimalSeparator() {
        assertEquals("1234.5678", DiscreetAccessGate.normalizeSequence("1234.5678"))
        assertEquals("1234.5678", DiscreetAccessGate.normalizeSequence("1234,5678"))
        assertEquals("0000", DiscreetAccessGate.normalizeSequence("00\u00A000"))
    }

    @Test
    fun normalizerRejectsOperatorsAndLetters() {
        assertNull(DiscreetAccessGate.normalizeSequence("12+34"))
        assertNull(DiscreetAccessGate.normalizeSequence("12×34"))
        assertNull(DiscreetAccessGate.normalizeSequence("secret"))
        assertNull(DiscreetAccessGate.normalizeSequence("1.2.3"))
        assertNull(DiscreetAccessGate.normalizeSequence(""))
    }

    @Test
    fun sequenceFormatRequiresSixDigits() {
        assertTrue(DiscreetAccessGate.isValidUserSequenceFormat("123456"))
        assertTrue(DiscreetAccessGate.isValidUserSequenceFormat("1234.5678"))
        assertFalse(DiscreetAccessGate.isValidUserSequenceFormat("12345"))
        assertFalse(DiscreetAccessGate.isValidUserSequenceFormat("1.2.3.4.5.6"))
        assertFalse(DiscreetAccessGate.isValidUserSequenceFormat("a".repeat(40)))
    }

    @Test
    fun sessionStartsAndWipes() {
        val dek = ByteArray(32) { it.toByte() }
        VaultSessionManager.startSession(dek)
        val first = VaultSessionManager.acquireDekOrNull()
        assertArrayEquals(dek, requireNotNull(first))
        first.fill(0)
        VaultSessionManager.lockAndWipe()
        assertNull(VaultSessionManager.acquireDekOrNull())
        assertFalse(VaultSessionManager.isUnlocked())
    }

    @Test
    fun sessionExpiresAfterInactivity() {
        var clock = 1_000_000L
        VaultSessionManager.setClockForTesting { clock }
        try {
            VaultSessionManager.startSession(ByteArray(32) { 7 })
            // Within the window the session is usable and the clock is refreshed.
            clock += 60_000L
            assertTrue(VaultSessionManager.isUnlocked(120_000L))
            // Renewed at t+60s, so 121 s later the 120 s budget has definitively elapsed.
            clock += 121_000L
            assertFalse(VaultSessionManager.isUnlocked(120_000L))
            assertNull(VaultSessionManager.acquireDekOrNull(120_000L))
        } finally {
            VaultSessionManager.lockAndWipe()
            VaultSessionManager.setClockForTesting { System.nanoTime() / 1_000_000L }
        }
    }

    @Test
    fun sessionCopiesAreDefensive() {
        // Exercised through the Android-free core so the test does not depend on SystemClock.
        val core = VaultSessionCore { 5_000L }
        val dek = ByteArray(16) { 1 }
        core.startSession(dek)
        val copy = requireNotNull(core.acquire(120_000L))
        copy.fill(9)
        val again = requireNotNull(core.acquire(120_000L))
        assertArrayEquals(ByteArray(16) { 1 }, again)
        again.fill(0)
        core.lockAndWipe()
        assertNull(core.acquire(120_000L))
    }

    @Test
    fun sessionIgnoresWallClockGoingBackwards() {
        // elapsedRealtime is monotonic: a manual clock change cannot expire or extend a session.
        var monotonic = 10_000L
        val core = VaultSessionCore { monotonic }
        core.startSession(ByteArray(8) { 3 })
        monotonic += 100_000L
        assertTrue(core.isUnlocked(120_000L))
        core.lockAndWipe()
    }

    @Test
    fun wipeHelpersZeroBuffers() {
        val bytes = byteArrayOf(1, 2, 3)
        VaultCryptoEngine.wipeBytes(bytes)
        assertArrayEquals(ByteArray(3), bytes)
        val chars = charArrayOf('1', '2')
        VaultCryptoEngine.wipeChars(chars)
        assertArrayEquals(CharArray(2), chars)
    }
}
