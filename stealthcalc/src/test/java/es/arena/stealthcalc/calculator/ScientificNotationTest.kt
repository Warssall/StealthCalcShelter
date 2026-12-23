/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for scientific notation in the exact (AOSP-derived) engine path.
 *
 * The engine used to silently swallow `e`/`E` after digits, so `1e5` evaluated to `15` and
 * `1.5e-3` to `1.5·e − 3` — and because the exact engine has priority over the text engine in
 * [CalculatorPresenter.evaluate], those wrong values were what the user saw.  These tests pin the
 * corrected behaviour (scientific notation is rewritten to exact `×10^(…)` powers).
 */
class ScientificNotationTest {

    private fun exact(text: String): String = ExactEngine.evaluate(text, false).let { value ->
        val nice = try {
            value.toNiceString()
        } catch (_: Throwable) {
            null
        }
        // The presenter prefers toNiceString and falls back to toStringTruncated.
        if (!nice.isNullOrBlank() && !nice.contains("NaN")) nice
        else value.toStringTruncated(12)
    }

    @Test
    fun normalizeRewritesExponentsToPowersOfTen() {
        assertEquals("1×10^(5)", ExactEngine.normalizeScientificNotation("1e5"))
        assertEquals("1.5×10^(-3)", ExactEngine.normalizeScientificNotation("1.5e-3"))
        assertEquals("2×10^(10)", ExactEngine.normalizeScientificNotation("2E10"))
        // Unicode minus (the on-screen operator) is accepted as a sign too.
        assertEquals("1.5×10^(−3)", ExactEngine.normalizeScientificNotation("1.5e−3"))
    }

    @Test
    fun normalizeKeepsEulerConstantAndFunctions() {
        // A standalone e/E is the Euler constant, never an exponent.
        assertEquals("e^2", ExactEngine.normalizeScientificNotation("e^2"))
        assertEquals("5×e", ExactEngine.normalizeScientificNotation("5e"))
        // Function names containing 'e' must not be rewritten.
        assertEquals("2×exp(1)", ExactEngine.normalizeScientificNotation("2exp(1)"))
        assertEquals("ceil(0.5)", ExactEngine.normalizeScientificNotation("ceil(0.5)"))
    }

    @Test
    fun oneE5IsOneHundredThousand() {
        assertEquals("100000", exact("1e5"))
    }

    @Test
    fun onePointFiveEMinusThreeIsExact() {
        val value = ExactEngine.evaluate("1.5e-3", false)
        // 1.5·10⁻³ = 3/2000: the exact path may render the fraction form (as with 0.1+0.2 → 3/10).
        val v = exact("1.5e-3")
        assertTrue(
            "1.5e-3 must render as 3/2000 or 0.0015, got $v",
            v == "3/2000" || v.startsWith("0.0015")
        )
        val d = value.doubleValue()
        assertTrue("1.5e-3 must be numerically 0.0015, got $d", kotlin.math.abs(d - 0.0015) < 1e-18)
    }

    @Test
    fun twoE10IsTwentyBillion() {
        assertEquals("20000000000", exact("2E10"))
    }

    @Test
    fun fiveE2IsFiveHundred() {
        assertEquals("500", exact("5e2"))
    }

    @Test
    fun eulerConstantStillWorks() {
        // e² ≈ 7.38905609893…
        val v = exact("e^2")
        assertTrue("e^2 must be ≈7.389056, got $v", v.startsWith("7.389056"))
    }

    @Test
    fun trailingEIsTheConstant() {
        // 5·e ≈ 13.59140914…  The exact engine may render it back as the compact form "5e".
        val value = ExactEngine.evaluate("5e", false)
        val v = exact("5e")
        assertTrue("5e must render numerically or as the exact form, got $v", v.startsWith("13.591409") || v == "5e")
        val d = value.doubleValue()
        assertTrue("5e must be numerically 5·e, got $d", kotlin.math.abs(d - 13.591409142295) < 1e-9)
    }

    @Test
    fun exactPathStillPrefersExactFractions() {
        // 0.1 + 0.2 is exactly 3/10 in the constructive-real engine.
        assertEquals("3/10", exact("0.1+0.2"))
    }

    @Test
    fun textEngineAgreesWithExactEngineOnNotation() {
        // Cross-check the two engines on the same inputs (presenter: exact first, text fallback).
        for (expr in listOf("1e5", "5e2", "2E10")) {
            val exactValue = ExactEngine.evaluate(expr, false)
            val textValue = TextExpressionEngine().evaluate(expr)
            val exactDouble = exactValue.doubleValue()
            val textDouble = when (val v = textValue) {
                is CalcValue.Real -> v.decimal.toDouble()
                else -> v.toDouble()
            }
            assertEquals("engines disagree on $expr", textDouble, exactDouble, exactDouble * 1e-9)
        }
    }
}
