/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EquationSolverTest {

    private val solver = EquationSolver(AngleUnit.RAD)

    private fun roots(equation: String): List<String> =
        solver.solve(equation).solutions.map { it.display() }

    @Test
    fun linearEquation() {
        val result = solver.solve("2x+3=7")
        assertEquals("x", result.variable)
        assertEquals(listOf("2"), result.solutions.map { it.display() })
        assertEquals("linear", result.method)
    }

    @Test
    fun quadraticWithTwoRealRoots() {
        assertEquals(listOf("3", "2"), roots("x^2-5x+6=0"))
    }

    @Test
    fun quadraticWithComplexRoots() {
        val r = solver.solve("x^2+1=0")
        assertEquals(1, r.solutions.size)
        val pair = r.solutions.first()
        assertTrue(pair is Solution.ComplexPair)
        assertEquals(0.0, (pair as Solution.ComplexPair).re, 1e-12)
        assertEquals(1.0, pair.im, 1e-12)
    }

    @Test
    fun quadraticWithIrrationalRoots() {
        val values = roots("x^2=2")
        assertEquals(2, values.size)
        assertTrue(values.any { it.startsWith("1.4142135623") })
        assertTrue(values.any { it.startsWith("−1.4142135623") })
    }

    @Test
    fun doubleRoot() {
        assertEquals(listOf("1"), roots("x^2-2x+1=0"))
    }

    @Test
    fun equationNeedingSimplification() {
        assertEquals(listOf("-4"), roots("2(x-1)=4x+6"))
    }

    @Test
    fun transcendentalSolvedNumerically() {
        val values = roots("sin(x)=0.5")
        assertEquals(2, values.size)
        assertTrue(values[0].startsWith("0.5235987"))
        assertTrue(values[1].startsWith("2.61799"))
    }

    @Test
    fun logarithmInvertedAnalytically() {
        val values = roots("ln(x)=2")
        assertEquals(1, values.size)
        assertTrue(values[0].startsWith("7.3890560989"))
    }

    @Test
    fun exponentialFallsBackToNumericBracketing() {
        val result = solver.solve("2^x=8")
        assertEquals("numeric", result.method)
        assertEquals(1, result.solutions.size)
        assertEquals(3.0, (result.solutions.first() as Solution.Approx).value, 1e-6)
    }

    @Test
    fun numberTheoryHelpers() {
        assertEquals(6L, NumberTheory.gcd(24L, 18L))
        assertEquals(12L, NumberTheory.lcm(3L, 4L))
        assertTrue(NumberTheory.isPrime(97))
        assertEquals(listOf(2L, 2L, 3L, 5L), NumberTheory.factors(60L))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 10L, 12L, 15L, 20L, 30L, 60L), NumberTheory.divisors(60L))
    }

    @Test
    fun fractionsAreReduced() {
        val f = NumberTheory.parseFraction("6/8")
        assertEquals("3/4", f.toString())
        assertEquals(0.75, f.toDouble(), 1e-12)
    }

    @Test
    fun degreesMinutesSecondsRoundTrip() {
        val dms = NumberTheory.toDms(12.5)
        assertEquals(12, dms.first)
        assertEquals(30, dms.second)
        assertEquals(12.5, NumberTheory.fromDms(12, 30, 0.0), 1e-12)
    }
}
