/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Text-expression evaluator used by the modern calculator keyboard.
 *
 * Design notes
 * ------------
 * * Pure Kotlin/JVM: no Android dependency, fully unit-testable (`TextExpressionEngineTest`).
 * * Recursive descent with the usual scientific-calculator precedence:
 *      expression := term (('+'|'-') term)*
 *      term       := factor (('×'|'÷'|implicit) factor)*
 *      factor     := unary ('^' factor)?            // right associative
 *      unary      := ('-'|'+')* postfix
 *      postfix    := primary ('!' | '²' | '%')*
 *      primary    := number | constant | '(' expr ')' | function '(' expr ')' | '√' unary
 * * Numbers are kept as [BigDecimal] when exact (so 0.1 + 0.2 == 0.3 exactly) and fall back to
 *   [Double] only where the IEEE-754 domain is required (trigonometry, logs, complex powers).
 * * Complex numbers are supported for + - × ÷ ^ and the elementary functions.
 * * The exact AOSP engine remains available ([ExactEngine]) for high-precision rendering and for
 *   evaluating expressions restored from the legacy history database.
 */
package es.arena.stealthcalc.calculator

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.IEEErem
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/** Angle unit used by the trigonometric functions. */
enum class AngleUnit { DEG, RAD, GRAD }

/** A complex number with double precision components. */
data class Complex(val re: Double, val im: Double = 0.0) {
    val isReal: Boolean get() = im == 0.0 || (im.isNaN() && re.isFinite())

    operator fun plus(o: Complex) = Complex(re + o.re, im + o.im)
    operator fun minus(o: Complex) = Complex(re - o.re, im - o.im)
    operator fun times(o: Complex) = Complex(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: Complex): Complex {
        val d = o.re * o.re + o.im * o.im
        if (d == 0.0) throw CalcException(CalcErrorKind.DIVISION_BY_ZERO)
        return Complex((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
    }
    fun abs(): Double = hypot(re, im)
    fun arg(): Double = atan2(im, re)
    fun pow(o: Complex): Complex {
        if (o.im == 0.0 && im == 0.0 && re > 0.0) return Complex(re.pow(o.re), 0.0)
        if (abs() == 0.0) return if (o.re == 0.0 && o.im == 0.0) Complex(1.0) else Complex(0.0)
        val r = abs()
        val t = arg()
        val newR = exp(o.re * ln(r) - o.im * t)
        val newT = o.im * ln(r) + o.re * t
        return Complex(newR * cos(newT), newR * sin(newT))
    }
    override fun toString(): String = if (im == 0.0) fmt(re) else "${fmt(re)} ${if (im < 0) "−" else "+"} ${fmt(abs(im))}i"
    companion object {
        val ZERO = Complex(0.0)
        val ONE = Complex(1.0)
        val I = Complex(0.0, 1.0)
        private fun fmt(d: Double) = NumFormat.short(d)
    }
}

/** Numeric value produced by the evaluator: exact decimal when possible, complex when needed. */
sealed interface CalcValue {
    data class Real(val decimal: BigDecimal) : CalcValue
    data class Approx(val number: Double) : CalcValue
    data class Cplx(val number: Complex) : CalcValue

    fun toDouble(): Double = when (this) {
        is Real -> decimal.toDouble()
        is Approx -> number
        is Cplx -> if (number.im == 0.0) number.re else Double.NaN
    }

    fun toComplex(): Complex = when (this) {
        is Real -> Complex(decimal.toDouble())
        is Approx -> Complex(number)
        is Cplx -> number
    }

    val isExact: Boolean get() = this is Real
}

/** Numeric formatting shared by the calculator, units converter and physical constants. */
object NumFormat {

    /** Maximum significant digits used for approximate results. */
    const val DEFAULT_PRECISION: Int = 15

    fun short(d: Double): String {
        if (d.isNaN()) return "NaN"
        if (d.isInfinite()) return if (d > 0) "∞" else "−∞"
        if (d == 0.0) return "0"
        val abs = abs(d)
        if (abs >= 1e15 || abs < 1e-9) return sci(d, 10)
        var s = BigDecimal(d).round(MathContext(DEFAULT_PRECISION, RoundingMode.HALF_EVEN)).stripTrailingZeros().toPlainString()
        if (s == "-0") s = "0"
        return s.replace('-', '−')
    }

    fun sci(d: Double, digits: Int = 10): String {
        if (d == 0.0) return "0"
        val exp = floor(log10(abs(d))).toInt()
        val mant = d / 10.0.pow(exp)
        val m = BigDecimal(mant).setScale(digits - 1, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()
        return "${m.replace('-', '−')}E$exp"
    }

    /** Formats an exact decimal with a user-selectable number of fractional digits. */
    fun formatDecimal(value: BigDecimal, maxFractionDigits: Int, scientific: Boolean = false): String {
        if (scientific) return sci(value.toDouble(), maxFractionDigits + 1)
        val v = value.setScale(maxFractionDigits.coerceIn(0, 30), RoundingMode.HALF_EVEN).stripTrailingZeros()
        var s = if (v.scale() < 0) v.setScale(0).toPlainString() else v.toPlainString()
        if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
        if (s == "-0" || s.isEmpty()) s = "0"
        return s.replace('-', '−')
    }

    fun format(value: CalcValue, maxFractionDigits: Int, scientific: Boolean = false): String = when (value) {
        is CalcValue.Real -> formatDecimal(value.decimal, maxFractionDigits, scientific)
        is CalcValue.Approx -> if (scientific) sci(value.number, maxFractionDigits + 1) else short(value.number)
        is CalcValue.Cplx -> value.number.toString()
    }
}

/** Token produced by [Lexer]. */
internal sealed interface Tok {
    data class Num(val text: String) : Tok
    data class Id(val name: String) : Tok
    data class Sym(val ch: Char) : Tok
    data object End : Tok
}

internal class Lexer(private val src: String) {
    private var pos = 0
    fun next(): Tok {
        while (pos < src.length && src[pos].isWhitespace()) pos++
        if (pos >= src.length) return Tok.End
        val c = src[pos]
        if (c.isDigit() || (c == '.' && pos + 1 < src.length && src[pos + 1].isDigit())) {
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            // scientific notation: 1.5E3 / 1.5e−3 / 1.5e+3 / 1.5e3
            if (pos < src.length && (src[pos] == 'E' || src[pos] == 'e')) {
                val save = pos
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-' || src[pos] == '−')) pos++
                if (pos < src.length && src[pos].isDigit()) {
                    while (pos < src.length && src[pos].isDigit()) pos++
                } else {
                    pos = save
                }
            }
            return Tok.Num(src.substring(start, pos))
        }
        if (c.isLetter() || c == 'π' || c == '√' || c == '∞') {
            val start = pos
            pos++
            while (pos < src.length && (src[pos].isLetter() || src[pos] == '√')) pos++
            return Tok.Id(src.substring(start, pos))
        }
        pos++
        return Tok.Sym(c)
    }
}

/**
 * Recursive-descent evaluator over [CalcValue]s.
 *
 * @param degreeUnit angle unit used by sin/cos/tan and the inverse functions
 * @param implicitMultiplication treat `2(3+4)` and `2π` as products
 */
private val ADDITIVE_PERCENT = Regex("^(.+?)([-−+])([^+\\-−]+)%$")

internal val EXACT_PI = BigDecimal("3.14159265358979323846264338327950288419716939937510")
internal val EXACT_E = BigDecimal("2.71828182845904523536028747135266249775724709369996")

class TextExpressionEngine(
    var angleUnit: AngleUnit = AngleUnit.RAD,
    var implicitMultiplication: Boolean = true,
) {

    fun evaluate(text: String): CalcValue {
        if (text.isBlank()) throw CalcException(CalcErrorKind.SYNTAX)
        val lexer = Lexer(text)
        var current = lexer.next()
        fun peek(): Tok = current
        fun advance(): Tok { val t = current; current = lexer.next(); return t }

        val result = parseExpression({ peek() }, { advance() })
        if (peek() !is Tok.End) throw CalcException(CalcErrorKind.SYNTAX, "Unexpected input after expression")
        return applyPercentSubtleties(text, result)
    }

    /**
     * Phone calculators treat `A + B%` as `A + A·B/100` and `A − B%` as `A − A·B/100`, while keeping
     * `A × B%` and `A ÷ B%` as plain percentages.  The grammar evaluation yields the plain value,
     * so we re-evaluate the two additive forms when the expression has that shape.
     */
    private fun applyPercentSubtleties(text: String, parsed: CalcValue): CalcValue {
        val addPct = ADDITIVE_PERCENT.find(text)
        if (addPct != null) {
            val baseText = addPct.groupValues[1]
            val pctText = addPct.groupValues[3]
            if (baseText.isBlank() || pctText.isBlank()) return parsed
            return try {
                val base = parseExpressionText(baseText)
                val pct = parseExpressionText(pctText)
                val delta = mul(div(base, CalcValue.Real(BigDecimal(100))), pct)
                if (addPct.groupValues[2] == "-" || addPct.groupValues[2] == "−") sub(base, delta) else add(base, delta)
            } catch (_: CalcException) {
                parsed
            }
        }
        return parsed
    }

    // ------------------------------------------------------------------ grammar

    private fun parseTerm(peek: () -> Tok, advance: () -> Tok): CalcValue {
        var left = parseFactor(peek, advance)
        loop@ while (true) {
            val t = peek()
            when {
                t is Tok.Sym && (t.ch == '×' || t.ch == '*' || t.ch == '·') -> {
                    advance(); left = mul(left, parseFactor(peek, advance))
                }
                t is Tok.Sym && (t.ch == '÷' || t.ch == '/') -> {
                    advance()
                    val right = parseFactor(peek, advance)
                    if (!isZero(right)) left = div(left, right) else left = div(left, right) // div throws
                }
                t is Tok.Sym && t.ch == '%' -> {
                    // "50%" is 0.5 and "3×50%" is 1.5.  The additive phone-calculator semantics
                    // ("200+10%" == 220) are resolved a posteriori by [applyPercentSubtleties].
                    advance(); left = div(left, CalcValue.Real(BigDecimal(100)))
                }
                implicitMultiplication && startsPrimary(t) -> {
                    left = mul(left, parseFactor(peek, advance))
                }
                else -> break@loop
            }
        }
        return left
    }

    private fun startsPrimary(t: Tok): Boolean = when (t) {
        is Tok.Num -> true
        is Tok.Id -> true
        is Tok.Sym -> t.ch == '('
        else -> false
    }

    private fun parseFactor(peek: () -> Tok, advance: () -> Tok): CalcValue {
        val base = parseUnary(peek, advance)
        val t = peek()
        if (t is Tok.Sym && t.ch == '^') {
            advance()
            val exp = parseFactor(peek, advance) // right associative
            return pow(base, exp)
        }
        return base
    }

    private fun parseUnary(peek: () -> Tok, advance: () -> Tok): CalcValue {
        val t = peek()
        if (t is Tok.Sym && (t.ch == '-' || t.ch == '−')) {
            advance(); return neg(parseUnary(peek, advance))
        }
        if (t is Tok.Sym && t.ch == '+') {
            advance(); return parseUnary(peek, advance)
        }
        var value = parsePrimary(peek, advance)
        loop@ while (true) {
            val p = peek()
            when {
                p is Tok.Sym && p.ch == '!' -> { advance(); value = factorial(value) }
                p is Tok.Sym && p.ch == '²' -> { advance(); value = mul(value, value) }
                else -> break@loop
            }
        }
        return value
    }

    private fun parsePrimary(peek: () -> Tok, advance: () -> Tok): CalcValue {
        when (val t = peek()) {
            is Tok.Num -> {
                advance()
                return CalcValue.Real(
                    try { BigDecimal(t.text) } catch (_: NumberFormatException) {
                        throw CalcException(CalcErrorKind.SYNTAX, "Bad number ${t.text}")
                    }
                )
            }
            is Tok.Id -> {
                advance()
                val name = t.name
                when (name) {
                    "π", "pi" -> return CalcValue.Real(EXACT_PI)
                    "e" -> return CalcValue.Real(EXACT_E)
                    "i" -> return CalcValue.Cplx(Complex.I)
                    "∞" -> return CalcValue.Approx(Double.POSITIVE_INFINITY)
                    "√" -> return sqrtValue(parseUnary(peek, advance))
                    "abs" -> return applyUnaryCall(peek, advance) { v ->
                        if (v is CalcValue.Real) CalcValue.Real(v.decimal.abs()) else CalcValue.Approx(v.toComplex().abs())
                    }
                    "round" -> return applyUnaryCall(peek, advance) { v ->
                        if (v is CalcValue.Real) CalcValue.Real(v.decimal.setScale(0, RoundingMode.HALF_UP))
                        else CalcValue.Approx(Math.rint(v.toDouble()))
                    }
                    "floor" -> return applyUnaryCall(peek, advance) { v -> CalcValue.Approx(floor(v.toDouble())) }
                    "ceil" -> return applyUnaryCall(peek, advance) { v -> CalcValue.Approx(Math.ceil(v.toDouble())) }
                    "sign" -> return applyUnaryCall(peek, advance) { v ->
                        CalcValue.Real(BigDecimal(v.toDouble().compareTo(0.0)))
                    }
                    "sin", "cos", "tan", "asin", "acos", "atan", "arcsin", "arccos", "arctan",
                    "sinh", "cosh", "tanh", "ln", "log", "log2", "lg", "exp", "sqrt", "cbrt",
                    "abs2", "re", "im", "arg", "gcd", "lcm" -> {
                        val arg = if (name == "gcd" || name == "lcm") {
                            // two comma separated arguments
                            expectOpen(peek, advance)
                            val a = parseExpression(peek, advance)
                            expectComma(peek, advance)
                            val b = parseExpression(peek, advance)
                            expectClose(peek, advance)
                            return intBinary(name, a, b)
                        } else {
                            applyUnaryCall(peek, advance, keep = true) // handled below
                        }
                        return applyFunction(name, arg)
                    }
                    else -> throw CalcException(CalcErrorKind.UNSUPPORTED, "Unknown function '$name'")
                }
            }
            is Tok.Sym -> {
                if (t.ch == '(') {
                    advance()
                    val v = parseExpression(peek, advance)
                    val close = peek()
                    if (close !is Tok.Sym || close.ch != ')') throw CalcException(CalcErrorKind.SYNTAX)
                    advance()
                    return v
                }
                if (t.ch == ')') throw CalcException(CalcErrorKind.SYNTAX)
                throw CalcException(CalcErrorKind.SYNTAX, "Unexpected '${t.ch}'")
            }
            Tok.End -> throw CalcException(CalcErrorKind.SYNTAX, "Unexpected end of expression")
        }
    }

    /** Public entry point for the exact grammar (used by the equation solver's rational fit). */
    internal fun parseExpressionText(text: String): CalcValue {
        val lexer = Lexer(text)
        var current = lexer.next()
        fun peek(): Tok = current
        fun advance(): Tok { val t = current; current = lexer.next(); return t }
        val value = parseExpression({ peek() }, { advance() })
        if (peek() !is Tok.End) throw CalcException(CalcErrorKind.SYNTAX, "Unexpected input after expression")
        return value
    }

    private fun parseExpression(peek: () -> Tok, advance: () -> Tok): CalcValue {
        var left = parseTerm(peek, advance)
        while (true) {
            val t = peek()
            if (t is Tok.Sym && (t.ch == '+' || t.ch == '-' || t.ch == '−')) {
                advance()
                val right = parseTerm(peek, advance)
                left = if (t.ch == '+') add(left, right) else sub(left, right)
            } else break
        }
        return left
    }

    private fun expectOpen(peek: () -> Tok, advance: () -> Tok) {
        val t = peek()
        if (t !is Tok.Sym || t.ch != '(') throw CalcException(CalcErrorKind.SYNTAX)
        advance()
    }

    private fun expectComma(peek: () -> Tok, advance: () -> Tok) {
        val t = peek()
        if (t !is Tok.Sym || (t.ch != ',' && t.ch != ';')) throw CalcException(CalcErrorKind.SYNTAX)
        advance()
    }

    private fun expectClose(peek: () -> Tok, advance: () -> Tok) {
        val t = peek()
        if (t !is Tok.Sym || t.ch != ')') throw CalcException(CalcErrorKind.SYNTAX)
        advance()
    }

    /** Parses `name(args…)` and returns the single argument (comma args rejected except gcd/lcm). */
    private fun applyUnaryCall(
        peek: () -> Tok,
        advance: () -> Tok,
        keep: Boolean = false,
        fn: ((CalcValue) -> CalcValue)? = null,
    ): CalcValue {
        expectOpen(peek, advance)
        val arg = parseExpression(peek, advance)
        expectClose(peek, advance)
        if (keep) return arg
        return fn?.invoke(arg) ?: arg
    }

    private fun applyFunction(name: String, v: CalcValue): CalcValue {
        if (v is CalcValue.Cplx && v.number.im != 0.0) return complexFunction(name, v.number)
        val x = v.toDouble()
        return when (name) {
            "sin" -> CalcValue.Approx(sin(toRadians(x)))
            "cos" -> CalcValue.Approx(cos(toRadians(x)))
            "tan" -> CalcValue.Approx(tan(toRadians(x)))
            "asin", "arcsin" -> CalcValue.Approx(fromRadians(asin(clampUnit(x))))
            "acos", "arccos" -> CalcValue.Approx(fromRadians(acos(clampUnit(x))))
            "atan", "arctan" -> CalcValue.Approx(fromRadians(atan(x)))
            "sinh" -> CalcValue.Approx(sinh(x))
            "cosh" -> CalcValue.Approx(cosh(x))
            "tanh" -> CalcValue.Approx(tanh(x))
            "ln" -> {
                if (x <= 0) {
                    if (x == 0.0) throw CalcException(CalcErrorKind.DOMAIN)
                    return CalcValue.Cplx(Complex(ln(abs(x)), Math.PI))
                }
                CalcValue.Approx(ln(x))
            }
            "log", "lg" -> {
                if (x <= 0) {
                    if (x == 0.0) throw CalcException(CalcErrorKind.DOMAIN)
                    return CalcValue.Cplx(Complex(log10(abs(x)), Math.PI / ln(10.0)))
                }
                CalcValue.Approx(log10(x))
            }
            "log2" -> {
                if (x <= 0) throw CalcException(CalcErrorKind.DOMAIN)
                CalcValue.Approx(ln(x) / ln(2.0))
            }
            "exp" -> CalcValue.Approx(exp(x))
            "sqrt" -> sqrtValue(v as? CalcValue ?: v)
            "cbrt" -> CalcValue.Approx(Math.cbrt(x))
            "re" -> CalcValue.Approx(v.toComplex().re)
            "im" -> CalcValue.Approx(v.toComplex().im)
            "arg" -> CalcValue.Approx(v.toComplex().arg())
            else -> throw CalcException(CalcErrorKind.UNSUPPORTED, "Unknown function '$name'")
        }
    }

    private fun complexFunction(name: String, z: Complex): CalcValue = when (name) {
        "ln" -> CalcValue.Cplx(Complex(ln(z.abs()), z.arg()))
        "log", "lg" -> CalcValue.Cplx(Complex(ln(z.abs()) / ln(10.0), z.arg() / ln(10.0)))
        "exp" -> CalcValue.Cplx(Complex(exp(z.re) * cos(z.im), exp(z.re) * sin(z.im)))
        "sqrt" -> CalcValue.Cplx(z.pow(Complex(0.5)))
        "sin" -> CalcValue.Cplx(Complex(sin(z.re) * cosh(z.im), cos(z.re) * sinh(z.im)))
        "cos" -> CalcValue.Cplx(Complex(cos(z.re) * cosh(z.im), -sin(z.re) * sinh(z.im)))
        "re" -> CalcValue.Approx(z.re)
        "im" -> CalcValue.Approx(z.im)
        "abs", "abs2" -> CalcValue.Approx(z.abs())
        "arg" -> CalcValue.Approx(z.arg())
        else -> throw CalcException(CalcErrorKind.UNSUPPORTED, "Function '$name' is not supported for complex numbers")
    }

    private fun intBinary(name: String, a: CalcValue, b: CalcValue): CalcValue {
        val x = a.toDouble()
        val y = b.toDouble()
        if (x != floor(x) || y != floor(y)) throw CalcException(CalcErrorKind.DOMAIN, "$name requires integers")
        if (name == "lcm") return CalcValue.Real(BigDecimal(lcm(x.toLong(), y.toLong())))
        return CalcValue.Real(BigDecimal(gcd(x.toLong(), y.toLong())))
    }

    // ------------------------------------------------------------------ arithmetic

    private fun isZero(v: CalcValue): Boolean = when (v) {
        is CalcValue.Real -> v.decimal.signum() == 0
        is CalcValue.Approx -> v.number == 0.0
        is CalcValue.Cplx -> v.number.re == 0.0 && v.number.im == 0.0
    }

    private fun add(a: CalcValue, b: CalcValue): CalcValue = when {
        a is CalcValue.Real && b is CalcValue.Real -> promote(CalcValue.Real(a.decimal.add(b.decimal)))
        a is CalcValue.Cplx || b is CalcValue.Cplx -> CalcValue.Cplx(a.toComplex() + b.toComplex())
        else -> CalcValue.Approx(a.toDouble() + b.toDouble())
    }

    private fun sub(a: CalcValue, b: CalcValue): CalcValue = when {
        a is CalcValue.Real && b is CalcValue.Real -> promote(CalcValue.Real(a.decimal.subtract(b.decimal)))
        a is CalcValue.Cplx || b is CalcValue.Cplx -> CalcValue.Cplx(a.toComplex() - b.toComplex())
        else -> CalcValue.Approx(a.toDouble() - b.toDouble())
    }

    private fun mul(a: CalcValue, b: CalcValue): CalcValue = when {
        a is CalcValue.Real && b is CalcValue.Real -> promote(CalcValue.Real(a.decimal.multiply(b.decimal)))
        a is CalcValue.Cplx || b is CalcValue.Cplx -> CalcValue.Cplx(a.toComplex() * b.toComplex())
        else -> CalcValue.Approx(a.toDouble() * b.toDouble())
    }

    private fun div(a: CalcValue, b: CalcValue): CalcValue {
        if (isZero(b)) throw CalcException(CalcErrorKind.DIVISION_BY_ZERO)
        return when {
            a is CalcValue.Real && b is CalcValue.Real -> {
                val q = try {
                    a.decimal.divide(b.decimal, MathContext(34, RoundingMode.HALF_EVEN))
                } catch (_: ArithmeticException) {
                    null
                }
                if (q != null) promote(CalcValue.Real(q)) else CalcValue.Approx(a.toDouble() / b.toDouble())
            }
            a is CalcValue.Cplx || b is CalcValue.Cplx -> CalcValue.Cplx(a.toComplex() / b.toComplex())
            else -> CalcValue.Approx(a.toDouble() / b.toDouble())
        }
    }

    private fun neg(v: CalcValue): CalcValue = when (v) {
        is CalcValue.Real -> CalcValue.Real(v.decimal.negate())
        is CalcValue.Approx -> CalcValue.Approx(-v.number)
        is CalcValue.Cplx -> CalcValue.Cplx(Complex(-v.number.re, -v.number.im))
    }

    private fun pow(a: CalcValue, b: CalcValue): CalcValue {
        if (a is CalcValue.Real && b is CalcValue.Real) {
            val exp = b.decimal
            // exact integer powers
            if (exp.stripTrailingZeros().scale() <= 0 && exp.abs() <= BigDecimal(100_000)) {
                val n = exp.toInt()
                if (n >= 0) return promote(CalcValue.Real(a.decimal.pow(n, MathContext(64))))
                if (a.decimal.signum() != 0) return CalcValue.Approx(a.toDouble().pow(n.toDouble()))
            }
            if (a.decimal.signum() < 0 && exp.stripTrailingZeros().scale() > 0) {
                // negative base with fractional exponent → principal complex value
                val c = a.toComplex().pow(b.toComplex())
                return if (Math.abs(c.im) < 1e-12 * Math.abs(c.re).coerceAtLeast(1.0)) CalcValue.Approx(c.re) else CalcValue.Cplx(c)
            }
        }
        val c = a.toComplex().pow(b.toComplex())
        return if (Math.abs(c.im) < 1e-12 * Math.abs(c.re).coerceAtLeast(1.0)) CalcValue.Approx(c.re) else CalcValue.Cplx(c)
    }

    private fun factorial(v: CalcValue): CalcValue {
        if (v is CalcValue.Real) {
            val n = v.decimal
            if (n.stripTrailingZeros().scale() > 0 || n.signum() < 0) {
                // Γ(n+1) for non-integers, domain error for negative integers
                if (n.signum() < 0 && n.stripTrailingZeros().scale() <= 0) throw CalcException(CalcErrorKind.DOMAIN)
                return CalcValue.Approx(gamma(n.toDouble() + 1.0))
            }
            if (n > BigDecimal(200_000)) throw CalcException(CalcErrorKind.OVERFLOW)
            var acc = BigDecimal.ONE
            var k = 2
            val target = n.toInt()
            while (k <= target) { acc = acc.multiply(BigDecimal(k)); k++ }
            return CalcValue.Real(acc)
        }
        val x = v.toDouble()
        if (x < 0 && x == floor(x)) throw CalcException(CalcErrorKind.DOMAIN)
        return CalcValue.Approx(gamma(x + 1.0))
    }

    private fun sqrtValue(v: CalcValue): CalcValue {
        if (v is CalcValue.Real) {
            if (v.decimal.signum() >= 0) {
                // Fast path for perfect squares keeps sqrt(144) == 12 exactly.
                val d = v.decimal.toDouble()
                val r = sqrt(d)
                if (r == floor(r) && d == floor(d) && d < 1e15) return CalcValue.Real(BigDecimal(r.toLong()))
                // Newton iteration gives 20+ correct digits, matching the exact-math promise.
                return CalcValue.Real(bigSqrt(v.decimal, 22))
            }
            return CalcValue.Cplx(Complex(0.0, sqrt(-v.decimal.toDouble())))
        }
        val c = v.toComplex()
        if (c.im == 0.0 && c.re >= 0) return CalcValue.Approx(sqrt(c.re))
        return CalcValue.Cplx(c.pow(Complex(0.5)))
    }

    /**
     * Square root of a non-negative decimal using the Newton–Raphson iteration
     * `x(n+1) = (x(n) + value / x(n)) / 2`.  `BigDecimal.sqrt` only exists from Android 13, so
     * this helper keeps full precision down to minSdk 26.
     */
    private fun bigSqrt(value: BigDecimal, digits: Int): BigDecimal {
        if (value.signum() == 0) return BigDecimal.ZERO
        val mc = MathContext(digits + 6, RoundingMode.HALF_EVEN)
        var x = BigDecimal(Math.sqrt(value.toDouble()))
        if (x.signum() <= 0) x = BigDecimal.ONE
        repeat(12) {
            x = x.add(value.divide(x, mc), mc).divide(BigDecimal(2), mc)
        }
        return x.round(MathContext(digits, RoundingMode.HALF_EVEN)).stripTrailingZeros()
    }

    /** Collapses exact values whose decimal expansion is huge (e.g. 1/3) into approximations. */
    private fun promote(v: CalcValue.Real): CalcValue {
        val d = v.decimal
        return if (d.scale() > 40) CalcValue.Approx(d.toDouble()) else v
    }

    private fun clampUnit(x: Double): Double = when {
        x.isNaN() -> throw CalcException(CalcErrorKind.DOMAIN)
        x > 1.0 && x < 1.0 + 1e-12 -> 1.0
        x < -1.0 && x > -1.0 - 1e-12 -> -1.0
        x > 1.0 || x < -1.0 -> throw CalcException(CalcErrorKind.DOMAIN)
        else -> x
    }

    private fun toRadians(x: Double): Double = when (angleUnit) {
        AngleUnit.DEG -> Math.toRadians(x)
        AngleUnit.RAD -> x
        AngleUnit.GRAD -> x * Math.PI / 200.0
    }

    private fun fromRadians(x: Double): Double = when (angleUnit) {
        AngleUnit.DEG -> Math.toDegrees(x)
        AngleUnit.RAD -> x
        AngleUnit.GRAD -> x * 200.0 / Math.PI
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = abs(a); var y = abs(b)
        while (y != 0L) { val t = x % y; x = y; y = t }
        return x
    }

    private fun lcm(a: Long, b: Long): Long = if (a == 0L || b == 0L) 0 else abs(a / gcd(a, b) * b)

    /** Lanczos approximation of the gamma function (used for non-integer factorials). */
    private fun gamma(x: Double): Double {
        if (x < 0.5) return Math.PI / (sin(Math.PI * x) * gamma(1.0 - x))
        val g = 7
        val c = doubleArrayOf(
            0.99999999999980993, 676.5203681218851, -1259.1392167224028,
            771.32342877765313, -176.61502916214059, 12.507343278686905,
            -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7
        )
        val xm = x - 1.0
        var a = c[0]
        val t = xm + g + 0.5
        for (i in 1..g + 1) a += c[i] / (xm + i)
        return sqrt(2 * Math.PI) * t.pow(xm + 0.5) * exp(-t) * a
    }
}

/** Percentage helpers with the behaviour users expect from phone calculators. */
object PercentMath {
    /** `base + percent%` → base * (1 + p/100). */
    fun applyAdditive(base: Double, percent: Double): Double = base * (1.0 + percent / 100.0)
    fun applySubtractive(base: Double, percent: Double): Double = base * (1.0 - percent / 100.0)
}
