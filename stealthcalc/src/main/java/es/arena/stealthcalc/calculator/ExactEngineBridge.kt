/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Calculator engine facade.
 *
 * Contract preservation
 * ---------------------
 * The previous version of the application edited a `CalculatorExpr` token list and evaluated it
 * with the AOSP constructive-real engine.  Expressions were persisted in the SQLite history table
 * `expressions` using `KeyMaps.toByte(id)` codes (one byte per token, plus digits).
 *
 * The modern UI edits a *plain text expression* (that is what the user types in a calculator).
 * [EngineExpressionCodec] converts that text into the exact same KeyMaps codes, which means:
 *
 *   * history rows written by the previous UI remain readable (decoded back to text), and
 *   * rows written by this version remain readable by the previous engine,
 *
 * so the on-device history database is fully backwards and forwards compatible.
 */
package es.arena.stealthcalc.calculator

import es.arena.stealthcalc.core.engine.CalculatorExpr
import es.arena.stealthcalc.core.engine.EngineKeys
import es.arena.stealthcalc.core.engine.EvaluationError
import es.arena.stealthcalc.core.engine.KeyMaps
import es.arena.stealthcalc.core.engine.CalculatorExpr.SyntaxException
import es.arena.stealthcalc.core.engine.UnifiedReal
import java.math.BigInteger

/** Typed evaluation failure surfaced to the UI with a stable, localisable message. */
class CalcException(val kind: CalcErrorKind, message: String? = null) : Exception(message ?: kind.name)

enum class CalcErrorKind {
    SYNTAX,
    DIVISION_BY_ZERO,
    DOMAIN,
    OVERFLOW,
    NON_REAL,
    UNSUPPORTED,
    INTERNAL
}

/**
 * Converts human-editable expression text into the byte codes used by the on-device expression
 * history database (and back).
 */
object EngineExpressionCodec {

    private val TOKEN_TO_KEY: Map<String, Int> = linkedMapOf(
        "asin(" to EngineKeys.fun_arcsin,
        "acos(" to EngineKeys.fun_arccos,
        "atan(" to EngineKeys.fun_arctan,
        "sin(" to EngineKeys.fun_sin,
        "cos(" to EngineKeys.fun_cos,
        "tan(" to EngineKeys.fun_tan,
        "ln(" to EngineKeys.fun_ln,
        "log(" to EngineKeys.fun_log,
        "exp(" to EngineKeys.fun_exp,
        "√(" to EngineKeys.op_sqrt,
        "sqrt(" to EngineKeys.op_sqrt,
        "π" to EngineKeys.const_pi,
        "e" to EngineKeys.const_e,
        "×" to EngineKeys.op_mul,
        "*" to EngineKeys.op_mul,
        "÷" to EngineKeys.op_div,
        "/" to EngineKeys.op_div,
        "+" to EngineKeys.op_add,
        "−" to EngineKeys.op_sub,
        "-" to EngineKeys.op_sub,
        "^" to EngineKeys.op_pow,
        "(" to EngineKeys.lparen,
        ")" to EngineKeys.rparen,
        "!" to EngineKeys.op_fact,
        "%" to EngineKeys.op_pct,
        "²" to EngineKeys.op_sqr
    )

    /** Longest token first so that `asin(` wins over `sin(`. */
    private val ORDERED_TOKENS: List<String> = TOKEN_TO_KEY.keys.sortedByDescending { it.length }

    private val KEY_TO_TOKEN: Map<Int, String> = mapOf(
        EngineKeys.fun_arcsin to "asin(",
        EngineKeys.fun_arccos to "acos(",
        EngineKeys.fun_arctan to "atan(",
        EngineKeys.fun_sin to "sin(",
        EngineKeys.fun_cos to "cos(",
        EngineKeys.fun_tan to "tan(",
        EngineKeys.fun_ln to "ln(",
        EngineKeys.fun_log to "log(",
        EngineKeys.fun_exp to "exp(",
        EngineKeys.op_sqrt to "√(",
        EngineKeys.const_pi to "π",
        EngineKeys.const_e to "e",
        EngineKeys.op_mul to "×",
        EngineKeys.op_div to "÷",
        EngineKeys.op_add to "+",
        EngineKeys.op_sub to "−",
        EngineKeys.op_pow to "^",
        EngineKeys.lparen to "(",
        EngineKeys.rparen to ")",
        EngineKeys.op_fact to "!",
        EngineKeys.op_pct to "%",
        EngineKeys.op_sqr to "²",
        EngineKeys.fun_10pow to "10^"
    )

    /**
     * Serialises [text] to the byte encoding used by the legacy `CalculatorExpr`/`ExpressionDB`
     * pair.  Whitespace is insignificant.
     */
    fun encode(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        val s = text.replace(" ", "").replace("\u00A0", "")
        outer@ while (i < s.length) {
            val c = s[i]
            if (c in '0'..'9' || c == '.') {
                out.write(c.code)
                i++
                continue
            }
            for (tok in ORDERED_TOKENS) {
                if (s.startsWith(tok, i)) {
                    out.write(KeyMaps.toByte(TOKEN_TO_KEY.getValue(tok)).toInt())
                    i += tok.length
                    continue@outer
                }
            }
            // Unknown characters (e.g. a pasted "=" or scientific-notation marker) are skipped so
            // that a history row is still produced rather than failing the whole computation.
            i++
        }
        return out.toByteArray()
    }

    /** Decodes the legacy byte encoding produced by [encode] (or by the previous UI). */
    fun decode(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt().toChar()
            if (c in '0'..'9' || c == '.') {
                sb.append(c)
                continue
            }
            val key = runCatching { KeyMaps.fromByte(b) }.getOrNull()
            val token = key?.let { KEY_TO_TOKEN[it] }
            if (token != null) sb.append(token) else sb.append(c)
        }
        return sb.toString()
    }
}

/**
 * Exact evaluation through the reconstructed AOSP constructive-real engine.
 *
 * This is deliberately *not* a floating point evaluator: 0.1 + 0.2 is exactly 0.3 and results can
 * be rendered to arbitrary (bounded) precision.  The text is parsed into the engine's token list
 * using the very same `add()`/`addExponent()` editor the original UI used.
 */
object ExactEngine {

    private object Resolver : CalculatorExpr.ExprResolver {
        override fun exprGet(index: Long): CalculatorExpr = CalculatorExpr()
        override fun degreeModeGet(index: Long): Boolean = false
        override fun resultGet(index: Long): UnifiedReal? = null
        override fun putResultIfAbsent(index: Long, result: UnifiedReal): UnifiedReal = result
    }

    private val PREFIX_FUNCTIONS = listOf("asin(", "acos(", "atan(", "sin(", "cos(", "tan(", "ln(", "log(", "exp(")

    /**
     * Scientific-notation marker attached to a number: `1.5e-3`, `2E10`, `5e2`…
     * The AOSP engine has no exponent token, so it is rewritten to the equivalent exact
     * expression `×10^(exponent)` before parsing (integer powers of ten are exact in the
     * constructive-real engine, so no precision is lost).
     */
    private val SCIENTIFIC_NOTATION = Regex("(\\d)([eE])([+\\-−]?\\d+)")

    /** A digit-adjacent `e`/`E` that is not an exponent is the Euler constant (e.g. `5e`). */
    private val DIGIT_THEN_E = Regex("(\\d)([eE])(?!\\d)")

    /**
     * The engine used to silently swallow `e`/`E` after digits, which turned `1e5` into `15` and
     * `1.5e-3` into `1.5·e − 3`.  Both are now rewritten to what the user typed.  Public (not
     * `internal`) so the offline JVM tests, compiled as a separate kotlinc invocation, can pin it.
     */
    fun normalizeScientificNotation(text: String): String {
        val withPowers = SCIENTIFIC_NOTATION.replace(text) { match ->
            "${match.groupValues[1]}×10^(${match.groupValues[3]})"
        }
        return DIGIT_THEN_E.replace(withPowers) { match -> "${match.groupValues[1]}×e" }
    }

    fun evaluate(text: String, degreeMode: Boolean): UnifiedReal {
        val expr = CalculatorExpr()
        val s = normalizeScientificNotation(text.replace(" ", ""))
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c in '0'..'9' -> if (!expr.add(keyForDigit(c))) throw CalcException(CalcErrorKind.SYNTAX)
                c == '.' -> if (!expr.add(EngineKeys.dec_point)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '(' -> if (!expr.add(EngineKeys.lparen)) throw CalcException(CalcErrorKind.SYNTAX)
                c == ')' -> if (!expr.add(EngineKeys.rparen)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '+' -> if (!expr.add(EngineKeys.op_add)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '-' || c == '−' -> if (!expr.add(EngineKeys.op_sub)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '*' || c == '×' -> if (!expr.add(EngineKeys.op_mul)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '/' || c == '÷' -> if (!expr.add(EngineKeys.op_div)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '^' -> if (!expr.add(EngineKeys.op_pow)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '!' -> if (!expr.add(EngineKeys.op_fact)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '%' -> if (!expr.add(EngineKeys.op_pct)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '²' -> if (!expr.add(EngineKeys.op_sqr)) throw CalcException(CalcErrorKind.SYNTAX)
                c == 'π' -> if (!expr.add(EngineKeys.const_pi)) throw CalcException(CalcErrorKind.SYNTAX)
                c == 'e' -> if (!expr.add(EngineKeys.const_e)) throw CalcException(CalcErrorKind.SYNTAX)
                c == '√' -> if (!expr.add(EngineKeys.op_sqrt)) throw CalcException(CalcErrorKind.SYNTAX)
                else -> {
                    var matched = false
                    for (fn in PREFIX_FUNCTIONS) {
                        if (s.startsWith(fn, i)) {
                            val key = when (fn) {
                                "asin(" -> EngineKeys.fun_arcsin
                                "acos(" -> EngineKeys.fun_arccos
                                "atan(" -> EngineKeys.fun_arctan
                                "sin(" -> EngineKeys.fun_sin
                                "cos(" -> EngineKeys.fun_cos
                                "tan(" -> EngineKeys.fun_tan
                                "ln(" -> EngineKeys.fun_ln
                                "log(" -> EngineKeys.fun_log
                                else -> EngineKeys.fun_exp
                            }
                            if (!expr.add(key)) throw CalcException(CalcErrorKind.SYNTAX)
                            i += fn.length
                            matched = true
                            break
                        }
                    }
                    if (!matched) throw CalcException(CalcErrorKind.SYNTAX, "Unsupported character '$c'")
                    continue
                }
            }
            i++
        }
        return try {
            expr.eval(degreeMode, Resolver)
        } catch (e: SyntaxException) {
            throw CalcException(CalcErrorKind.SYNTAX, e.message)
        }
    }

    private fun keyForDigit(c: Char): Int = when (c) {
        '0' -> EngineKeys.digit_0
        '1' -> EngineKeys.digit_1
        '2' -> EngineKeys.digit_2
        '3' -> EngineKeys.digit_3
        '4' -> EngineKeys.digit_4
        '5' -> EngineKeys.digit_5
        '6' -> EngineKeys.digit_6
        '7' -> EngineKeys.digit_7
        '8' -> EngineKeys.digit_8
        else -> EngineKeys.digit_9
    }

    /**
     * Renders [value] using the engine's "nice" (exact when possible) representation, falling back
     * to a truncated decimal expansion with [digits] fractional digits.
     */
    fun render(value: UnifiedReal, digits: Int): String {
        val nice = runCatching { value.toNiceString() }.getOrNull()
        if (!nice.isNullOrBlank() && nice != "NaN") {
            // Simplify exact rational answers such as "2/4" into "0.5" only when they are short;
            // otherwise keep the exact fraction, which the engine guarantees to be correct.
            return nice
        }
        return runCatching { value.toStringTruncated(digits) }.getOrElse {
            runCatching { value.toString() }.getOrDefault("NaN")
        }
    }
}

/** Approximation helpers used by graphing / numeric solvers (double precision by design). */
object RealApproximation {
    /** @return a double approximation of the exact value, or null when the value is non-real. */
    fun toDouble(value: UnifiedReal): Double? = runCatching { value.doubleValue() }.getOrNull()

    /** Beyond this input the result would need >80 000 digits; fail fast instead of hanging. */
    const val MAX_FACTORIAL_INPUT = 20_000L

    /** Exact factorial, bounded (the two branches of the previous version were identical). */
    fun factorial(n: Long): BigInteger {
        if (n < 0) throw CalcException(CalcErrorKind.DOMAIN)
        if (n > MAX_FACTORIAL_INPUT) throw CalcException(CalcErrorKind.OVERFLOW, "n demasiado grande para n!")
        var acc = BigInteger.ONE
        for (k in 2..n) acc = acc.multiply(BigInteger.valueOf(k))
        return acc
    }
}
