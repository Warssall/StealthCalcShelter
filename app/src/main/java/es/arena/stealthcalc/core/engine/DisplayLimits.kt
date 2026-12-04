/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.core.engine

/**
 * Formatting limits shared by the engine and the presentation layer.
 *
 * These mirror the constants of the original AOSP `CalculatorResult` view, which the evaluator
 * referenced when deciding whether a result would be displayed in scientific notation.  Keeping
 * the same numbers guarantees that the modern renderer produces exactly the same "preferred
 * precision" decisions as the original ExactCalculator UI.
 */
object DisplayLimits {
    /** Maximum number of leading zeroes after the decimal point before switching to sci-notation. */
    const val MAX_LEADING_ZEROES: Int = 6

    /** Maximum number of trailing zeroes in the integer part before switching to sci-notation. */
    const val MAX_TRAILING_ZEROES: Int = 6
}
