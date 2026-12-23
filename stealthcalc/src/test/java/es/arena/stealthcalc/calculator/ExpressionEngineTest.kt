/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the text expression engine.  They run without Android because the engine
 * only depends on the JDK; the same assertions guard the exact arithmetic contract that the UI
 * relies on.
 */
class ExpressionEngineTest {

    private val rad = TextExpressionEngine(AngleUnit.RAD)
    private val deg = TextExpressionEngine(AngleUnit.DEG)

    private fun CalcValue.toPlain(digits: Int): String = when (this) {
        is CalcValue.Real -> decimal.round(java.math.MathContext(digits)).toPlainString()
        is CalcValue.Approx -> java.math.BigDecimal(number).toPlainString()
        is CalcValue.Cplx -> number.toString()
    }

    /** Renders a value the same way the presenter does, so tests assert on what users see. */
    private fun render(engine: TextExpressionEngine, text: String): String =
        presenterStyleFormat(engine.evaluate(text))

    private fun presenterStyleFormat(value: CalcValue): String = when (value) {
        is CalcValue.Real -> {
            val stripped = value.decimal.stripTrailingZeros()
            val plain = if (stripped.scale() < 0) stripped.setScale(0).toPlainString() else stripped.toPlainString()
            if (plain.length > 40) value.decimal.round(java.math.MathContext(20)).stripTrailingZeros().toPlainString()
            else plain
        }
        is CalcValue.Approx -> NumFormat.short(value.number)
        is CalcValue.Cplx -> {
            val re = NumFormat.short(value.number.re)
            val im = NumFormat.short(kotlin.math.abs(value.number.im))
            val sign = if (value.number.im < 0) "−" else "+"
            "$re $sign ${im}i"
        }
    }

    @Test
    fun additionIsExactForDecimalFractions() {
        assertEquals("0.3", render(rad, "0.1+0.2"))
    }

    @Test
    fun multiplicationBindsTighterThanAddition() {
        assertEquals("14", render(rad, "2+3×4"))
    }

    @Test
    fun powerIsRightAssociative() {
        assertEquals("512", render(rad, "2^3^2"))
    }

    @Test
    fun factorial() {
        assertEquals("120", render(rad, "5!"))
    }

    @Test
    fun trigUsesConfiguredAngleUnit() {
        assertEquals("1", render(deg, "sin(90)"))
    }

    @Test
    fun constantsHaveFullPrecision() {
        val pi = rad.evaluate("π")
        assertTrue("π must stay exact", pi is CalcValue.Real)
        assertTrue(pi.toPlain(50).startsWith("3.14159265358979323846"))
    }

    @Test
    fun implicitMultiplicationWithGrouping() {
        assertEquals("14", render(rad, "2(3+4)"))
    }

    @Test
    fun squareRootOfNonPerfectSquareIsPreciseToTwentyDigits() {
        val root = rad.evaluate("√2")
        assertTrue("√2 must be a high precision real", root is CalcValue.Real)
        assertTrue(root.toPlain(30).startsWith("1.41421356237309504880"))
    }

    @Test
    fun gcdAndLcm() {
        assertEquals("6", render(rad, "gcd(24,18)"))
        assertEquals("12", render(rad, "lcm(3,4)"))
    }

    @Test
    fun complexNumbers() {
        val value = render(rad, "i^2")
        assertTrue(value.contains("-1") || value.contains("−1"))
    }

    @Test
    fun phoneStylePercent() {
        assertEquals("220", render(rad, "200+10%"))
    }

    @Test
    fun divisionByZeroIsReportedAsDomainError() {
        try {
            rad.evaluate("1/0")
            throw AssertionError("expected CalcException")
        } catch (e: CalcException) {
            assertEquals(CalcErrorKind.DIVISION_BY_ZERO, e.kind)
        }
    }

    @Test
    fun unbalancedParenthesisIsSyntaxError() {
        try {
            rad.evaluate("(3")
            throw AssertionError("expected CalcException")
        } catch (e: CalcException) {
            assertEquals(CalcErrorKind.SYNTAX, e.kind)
        }
    }

    @Test
    fun logarithmOfNegativeReturnsComplexPrincipalValue() {
        // Documented behaviour: ln(-1) = iπ instead of an error, as in the scientific tradition.
        val value = presenterStyleFormat(rad.evaluate("ln(-1)"))
        // JUnit 4 argument order (message first): the offline JUnitLite runner also accepts this
        // order, so the same file compiles under both runners.
        assertTrue("ln(-1) was $value", value.contains("3.14159"))
    }

    @Test
    fun inverseSineOutOfDomainIsDomainError() {
        try {
            rad.evaluate("asin(2)")
            throw AssertionError("expected CalcException")
        } catch (e: CalcException) {
            assertEquals(CalcErrorKind.DOMAIN, e.kind)
        }
    }

}
