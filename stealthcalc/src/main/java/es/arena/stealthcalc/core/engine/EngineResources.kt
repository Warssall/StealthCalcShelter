/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Bridge between the reconstructed exact-math engine (derived from AOSP ExactCalculator,
 * Apache-2.0) and the presentation layer.
 *
 * The original engine referenced Android XML resource ids (`EngineKeys.op_add`, `R.string.error_nan`,
 * …) directly.  Keeping those ids as *stable opaque constants* in this single object allows the
 * engine to be compiled and unit-tested without inflating any XML resource, and lets the modern
 * Compose keyboard map its own buttons onto the very same ids used to serialise expressions in
 * the on-device SQLite history database (Expressions.db / `expressions` table).  This preserves
 * byte-for-byte backwards compatibility with expressions stored by previous versions.
 */
package es.arena.stealthcalc.core.engine

/** Human readable keyboard labels and accessibility descriptions used by [KeyMaps]. */
object EngineStrings {
    const val const_pi = "π"
    const val const_e = "e"
    const val op_sqrt = "\u221A"
    const val op_fact = "!"
    const val op_pct = "%"
    const val fun_sin = "sin"
    const val fun_cos = "cos"
    const val fun_tan = "tan"
    const val fun_arcsin = "arcsin"
    const val fun_arccos = "arccos"
    const val fun_arctan = "arctan"
    const val fun_ln = "ln"
    const val fun_log = "log"
    const val exponential = "e^"
    const val squared = "x\u00B2"
    const val lparen = "("
    const val rparen = ")"
    const val op_pow = "^"
    const val op_mul = "\u00D7"
    const val op_div = "\u00F7"
    const val op_add = "+"
    const val op_sub = "\u2212"
    const val dec_point = "."
    const val digit_0 = "0"
    const val digit_1 = "1"
    const val digit_2 = "2"
    const val digit_3 = "3"
    const val digit_4 = "4"
    const val digit_5 = "5"
    const val digit_6 = "6"
    const val digit_7 = "7"
    const val digit_8 = "8"
    const val digit_9 = "9"
    const val timeout = "Timeout"
    const val cancelled = "Cancelled"
    const val error_aborted = "Aborted"
    const val error_nan = "Not a number"
    const val error_overflow = "Overflow"
    const val error_syntax = "Syntax error"
    const val error_zero_divide = "Division by zero"
    const val dialog_timeout = "Computation timed out"
    const val ok_remove_timeout = "OK"
    const val desc_lparen = "left parenthesis"
    const val desc_rparen = "right parenthesis"
    const val desc_op_pow = "power"
    const val desc_op_fact = "factorial"
    const val desc_dec_point = "decimal point"
    const val desc_fun_sin = "sine"
    const val desc_fun_cos = "cosine"
    const val desc_fun_tan = "tangent"
    const val desc_fun_arcsin = "arc sine"
    const val desc_fun_arccos = "arc cosine"
    const val desc_fun_arctan = "arc tangent"
    const val desc_fun_ln = "natural logarithm"
    const val desc_fun_log = "logarithm"
    const val desc_fun_exp = "exponential"
}

/**
 * Stable keyboard ids.  Values are arbitrary but **must never change**, because the on-device
 * expression database serialises operators through [KeyMaps.toByte] and previously-shown
 * expressions are restored from bytes/bundles written by the CalculatorActivity of v1.0.0.
 */
object EngineKeys {
    const val NONE = 0

    // Digits 1..10 (0 is reserved for NONE / no key)
    const val digit_0 = 1
    const val digit_1 = 2
    const val digit_2 = 3
    const val digit_3 = 4
    const val digit_4 = 5
    const val digit_5 = 6
    const val digit_6 = 7
    const val digit_7 = 8
    const val digit_8 = 9
    const val digit_9 = 10

    const val dec_point = 11
    const val lparen = 12
    const val rparen = 13

    const val op_add = 21
    const val op_sub = 22
    const val op_mul = 23
    const val op_div = 24
    const val op_pow = 25
    const val op_fact = 26
    const val op_pct = 27
    const val op_sqr = 28
    const val op_sqrt = 29

    const val const_pi = 31
    const val const_e = 32

    const val fun_sin = 41
    const val fun_cos = 42
    const val fun_tan = 43
    const val fun_arcsin = 44
    const val fun_arccos = 45
    const val fun_arctan = 46
    const val fun_ln = 47
    const val fun_log = 48
    const val fun_exp = 49

    /** e^10 is kept for compatibility with expressions written by the AOSP "10^x" key. */
    const val fun_10pow = 50
}
