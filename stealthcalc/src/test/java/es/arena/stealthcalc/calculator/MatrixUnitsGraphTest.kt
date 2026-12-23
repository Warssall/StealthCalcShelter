/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class MatrixUnitsGraphTest {

    @Test
    fun determinant() {
        val a = Matrix.parse("1,2;3,4")
        assertEquals(BigDecimal("-2"), a.determinant().stripTrailingZeros())
    }

    @Test
    fun inverseTimesOriginalIsIdentity() {
        val a = Matrix.parse("4,7;2,6")
        val product = a * a.inverse()
        val identity = Matrix.identity(2)
        for (i in 0 until 2) for (j in 0 until 2) {
            assertTrue(product.get(i, j).subtract(identity.get(i, j)).abs() < BigDecimal("0.0000000001"))
        }
    }

    @Test
    fun multiplicationOfRectangularMatrices() {
        val a = Matrix.parse("1,2,3;4,5,6")
        val b = Matrix.parse("7,8;9,10;11,12")
        assertEquals(Matrix.parse("58,64;139,154").render(), (a * b).render())
    }

    @Test
    fun singularMatrixIsNotInvertible() {
        assertFalse(Matrix.parse("1,2;2,4").isInvertible())
    }

    @Test
    fun unitConversionIsExact() {
        val km = UnitConverter.convert("length", "km", "mi", BigDecimal.ONE)
        assertTrue(km.toPlainString().startsWith("0.62137119223733"))
        val celsius = UnitConverter.convert("temperature", "C", "F", BigDecimal("100"))
        assertEquals(212, celsius.round(java.math.MathContext(6)).toInt())
    }

    @Test
    fun binaryUnitsUsePowersOfTwo() {
        val mb = UnitConverter.convert("data", "gib", "mb", BigDecimal.ONE)
        assertTrue(mb.toPlainString().startsWith("1073.741824"))
    }

    @Test
    fun constantsArePresent() {
        val constants = ConstantsLibrary.all()
        assertTrue(constants.any { it.id == "pi" })
        assertTrue(constants.any { it.id == "c" && it.unit == "m/s" })
        assertTrue(constants.size >= 25)
    }

    @Test
    fun graphSamplingProducesWindowAndAsymptote() {
        val sample = GraphMath.sample("1/x", -3.0, 3.0, 201)
        assertEquals(202, sample.points.size)
        assertTrue(sample.asymptotes.any { kotlin.math.abs(it) <= 0.03 })
        assertTrue(sample.yMin < 0 && sample.yMax > 0)
    }

    @Test
    fun graphHandlesUndefinedRegions() {
        val sample = GraphMath.sample("sqrt(x)", -2.0, 4.0, 120)
        assertTrue(sample.points.any { it.defined })
        assertTrue(sample.points.any { !it.defined })
    }
}
