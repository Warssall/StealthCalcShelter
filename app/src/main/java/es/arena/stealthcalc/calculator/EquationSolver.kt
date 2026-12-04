/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Equation solver
 * ===============
 * 1. The equation is split on '=' and rewritten as `lhs - rhs`.
 * 2. Exact paths (sufficient for the vast majority of hand-written equations):
 *      * linear and quadratic equations are recognised by interpolating the residual at x = 0,1,2
 *        and verifying the fit at x = 3 and x = -1 (rational arithmetic, exact),
 *      * for quadratics the roots are reconstructed directly from the polynomial
 *        (rational / radical / complex conjugate pair),
 *      * isolated transcendental equations are inverted analytically when possible
 *        (`ln(x)=a`, `e^x=a`, `sin(x)=a`, `√x=a`, `x^n=a`).
 * 3. Numeric fallback: bracketing sieve + bisection over [-1000, 1000] works for any expression the
 *    evaluator understands (including non-polynomial ones), which is what a graphing calculator
 *    typically offers for such input.
 *
 * The variable name is normalised to `@` before evaluation, so `x`, `t`, `n`… all behave.
 */
package es.arena.stealthcalc.calculator

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

sealed interface Solution {
    data class Exact(val text: String) : Solution
    data class Approx(val value: Double) : Solution
    data class ComplexPair(val re: Double, val im: Double) : Solution
    data class Family(val text: String) : Solution

    fun display(): String = when (this) {
        is Exact -> text
        is Approx -> NumFormat.short(value)
        is ComplexPair -> "${NumFormat.short(re)} ± ${NumFormat.short(im)}i"
        is Family -> text
    }
}

data class SolveResult(
    val variable: String,
    val solutions: List<Solution>,
    val method: String,
    val notes: String? = null,
)

class EquationSolver(private val angleUnit: AngleUnit = AngleUnit.RAD) {

    private val engine = TextExpressionEngine(angleUnit, implicitMultiplication = true)

    fun solve(rawEquation: String, variable: String = "x"): SolveResult {
        val eq = rawEquation.trim()
        if (eq.isEmpty()) throw CalcException(CalcErrorKind.SYNTAX, "Ecuación vacía")
        val name = variable.trim().ifEmpty { "x" }
        if (!Regex("[a-zA-Z]").matches(name)) throw CalcException(CalcErrorKind.SYNTAX, "La variable debe ser una letra")
        val (lhs, rhs) = splitSides(eq, name)
        val residual = "($lhs)-($rhs)"

        // 0) Degenerate identity / contradiction
        val at0 = numericAt(residual, name, 0.0)
        if (at0 != null && at0 == 0.0) {
            val at1 = numericAt(residual, name, 1.0)
            val at7 = numericAt(residual, name, 7.0)
            if (at1 == 0.0 && at7 == 0.0) {
                return SolveResult(name, emptyList(), "identity", "La igualdad se cumple para cualquier valor de $name.")
            }
        }

        // 1) Exact polynomial fit (degree 2)
        val poly = fitQuadratic(residual, name)
        if (poly != null) {
            val solved = solveQuadratic(poly[0], poly[1], poly[2], name)
            if (solved != null) return solved
        }

        // 2) Analytic inversion of simple monotone equations
        analyticInverse(lhs, rhs, name)?.let { return it }

        // 3) Numeric fallback
        val roots = dedupe(numericRoots({ x -> numericAt(residual, name, x) }, -1000.0, 1000.0))
        if (roots.isEmpty()) {
            return SolveResult(name, emptyList(), "numeric", "No se han encontrado raíces reales en [−1000, 1000].")
        }
        return SolveResult(name, roots.map { Solution.Approx(it) }, "numeric")
    }

    /** Finds real roots of f(x)=0 over [from]..[to] (used by the graph analysis screen). */
    fun roots(expression: String, variable: String = "x", from: Double = -1000.0, to: Double = 1000.0): List<Double> {
        val text = "($expression)".let { normalizeVariable(it, variable) }
        return dedupe(numericRoots({ x -> numericAt(text, variable, x) }, from, to))
    }

    // ------------------------------------------------------------------ parsing helpers

    private fun splitSides(eq: String, variable: String): Pair<String, String> {
        val parts = eq.split('=').map { it.trim() }
        if (parts.size != 2) throw CalcException(CalcErrorKind.SYNTAX, "Usa exactamente un signo '='")
        if (parts[0].isEmpty() || parts[1].isEmpty()) throw CalcException(CalcErrorKind.SYNTAX, "Faltan términos en la ecuación")
        return normalizeVariable(parts[0], variable) to normalizeVariable(parts[1], variable)
    }

    /** Replaces the bare variable by `@`, inserting explicit multiplication where needed. */
    fun normalizeVariable(expr: String, variable: String): String {
        val v = Regex.escape(variable)
        var s = expr.replace('−', '-')
        s = s.replace(Regex("(?<![a-zA-Z])$v(?![a-zA-Z])"), "@")
        // implicit multiplication around @
        s = s.replace(Regex("(\\d)\\s*@"), "$1×@")
        s = s.replace(Regex("@\\s*(\\d)"), "@×$1")
        s = s.replace(Regex("@\\s*@"), "@×@")
        s = s.replace(Regex("@\\s*\\("), "@×(")
        s = s.replace(Regex("\\)\\s*@"), ")×@")
        s = s.replace(Regex("\\)\\s*\\("), ")×(")
        s = s.replace(Regex(";"), "×")
        return s
    }

    // ------------------------------------------------------------------ numeric values

    private fun numericAt(expression: String, variable: String, x: Double): Double? = try {
        val replaced = expression.replace(Regex("@"), "(${plainNumber(x)})")
        val value = engine.evaluate(replaced).toDouble()
        if (value.isFinite()) value else null
    } catch (_: Exception) {
        null
    }

    private fun plainNumber(x: Double): String = NumFormat.short(x).replace('−', '-')

    private fun rationalAt(expression: String, x: BigDecimal): BigDecimal? = try {
        val replaced = expression.replace(Regex("@"), "(${x.stripTrailingZeros().toPlainString()})")
        when (val v = engine.parseExpressionText(replaced)) {
            is CalcValue.Real -> v.decimal
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------ polynomial path

    private fun fitQuadratic(expression: String, variable: String): Array<BigDecimal>? {
        // Values at x = 0, 1, 2 must be exact rationals.
        val f0 = rationalAt(expression, BigDecimal.ZERO) ?: return null
        val f1 = rationalAt(expression, BigDecimal.ONE) ?: return null
        val f2 = rationalAt(expression, BigDecimal(2)) ?: return null
        // Newton forward differences: f(x) = f0 + d1·x + d2·x·(x-1)/2
        val d1 = f1.subtract(f0)
        val d2 = f2.subtract(f1.multiply(BigDecimal(2))).add(f0) // f2 - 2f1 + f0
        val a = d2.divide(BigDecimal(2), MC)
        val b = d1.subtract(a)
        val c = f0
        // Verify at x = 3, 4 and x = -1, -2 (reject non-polynomials).
        for (test in listOf(3, 4, -1, -2)) {
            val x = BigDecimal(test)
            val actual = rationalAt(expression, x) ?: return null
            val expected = a.multiply(x).add(b).multiply(x).add(c)
            if (actual.subtract(expected).abs() > BigDecimal("1E-18")) return null
        }
        return arrayOf(c.stripTrailingZeros(), b.stripTrailingZeros(), a.stripTrailingZeros())
    }

    private fun solveQuadratic(c: BigDecimal, b: BigDecimal, a: BigDecimal, variable: String): SolveResult? {
        if (a.signum() == 0) {
            if (b.signum() == 0) return null
            val root = c.negate().divide(b, MC)
            return SolveResult(variable, listOf(Solution.Exact(formatReal(root))), "linear")
        }
        val disc = b.multiply(b).subtract(BigDecimal(4).multiply(a).multiply(c))
        if (disc.signum() == 0) {
            val root = b.negate().divide(BigDecimal(2).multiply(a), MC)
            return SolveResult(variable, listOf(Solution.Exact(formatReal(root))), "quadratic", "Raíz doble")
        }
        val twoA = BigDecimal(2).multiply(a)
        if (disc.signum() > 0) {
            val sq = exactSqrt(disc)
            if (sq != null) {
                val r1 = b.negate().add(sq).divide(twoA, MC)
                val r2 = b.negate().subtract(sq).divide(twoA, MC)
                return SolveResult(variable, listOf(Solution.Exact(formatReal(r1)), Solution.Exact(formatReal(r2))), "quadratic")
            }
            val d = disc.toDouble()
            val r1 = (-b.toDouble() + sqrt(d)) / (2 * a.toDouble())
            val r2 = (-b.toDouble() - sqrt(d)) / (2 * a.toDouble())
            return SolveResult(variable, listOf(Solution.Approx(r1), Solution.Approx(r2)), "quadratic")
        }
        val re = (-b.toDouble()) / (2 * a.toDouble())
        val im = sqrt(-disc.toDouble()) / (2 * abs(a.toDouble()))
        return SolveResult(variable, listOf(Solution.ComplexPair(re, im)), "quadratic", "Sin raíces reales")
    }

    private fun exactSqrt(value: BigDecimal): BigDecimal? {
        val v = value.stripTrailingZeros()
        val scale = v.scale().coerceAtLeast(0)
        val num = v.unscaledValue()
        val den = BigDecimal.ONE.scaleByPowerOfTen(scale).toBigInteger()
        val numRoot = num.sqrt()
        val denRoot = den.sqrt()
        if (numRoot.multiply(numRoot) != num || denRoot.multiply(denRoot) != den) return null
        return BigDecimal(numRoot).divide(BigDecimal(denRoot), MC)
    }

    private fun formatReal(v: BigDecimal): String {
        val s = v.stripTrailingZeros()
        return if (s.scale() <= 0) s.toBigInteger().toString() else s.toPlainString()
    }

    // ------------------------------------------------------------------ analytic inverses

    /**
     * Handles the textbook single-function equations. Returns null when the shape is not matched
     * (the caller then falls back to numeric solving).
     */
    private fun analyticInverse(lhs: String, rhs: String, variable: String): SolveResult? {
        // expressions of the form "f(@) = constant"
        val direct = tryInvert(lhs, rhs, variable) ?: tryInvert(rhs, lhs, variable)
        return direct
    }

    private fun tryInvert(functionSide: String, constantSide: String, variable: String): SolveResult? {
        if (!functionSide.contains('@')) return null
        val constant = try {
            engine.evaluate(constantSide.replace("×", "*")).toDouble()
        } catch (_: Exception) {
            return null
        }
        val f = functionSide.replace(" ", "")

        val unitFactor = when (angleUnit) {
            AngleUnit.DEG -> 180.0 / Math.PI
            AngleUnit.RAD -> 1.0
            AngleUnit.GRAD -> 200.0 / Math.PI
        }
        return when {
            Regex("^(ln|log)\\(@\\)$").matches(f) -> {
                if (constant <= 0) return null
                val base = if (f.startsWith("ln")) Math.E else 10.0
                SolveResult(variable, listOf(Solution.Approx(Math.pow(base, constant))), "inverse-" + f.substringBefore('('))
            }
            f == "exp(@)" || f == "e^@" || f == "e^(@)" -> {
                if (constant <= 0) return SolveResult(variable, emptyList(), "inverse-exp", "Sin solución real")
                SolveResult(variable, listOf(Solution.Approx(ln(constant))), "inverse-exp")
            }
            Regex("^sqrt\\(@\\)$").matches(f) || f == "√(@)" || f == "√@" -> {
                if (constant < 0) return SolveResult(variable, emptyList(), "inverse-sqrt", "Sin solución real")
                SolveResult(variable, listOf(Solution.Exact(formatReal(BigDecimal(constant).multiply(BigDecimal(constant))))), "inverse-sqrt")
            }
            f == "sin(@)" -> {
                if (constant < -1 || constant > 1) return SolveResult(variable, emptyList(), "inverse-sin", "Sin solución real")
                val a = asin(constant) * unitFactor
                val b = (Math.PI - asin(constant)) * unitFactor
                SolveResult(variable, listOf(Solution.Approx(a), Solution.Approx(b)), "inverse-sin", "Soluciones en el periodo principal")
            }
            f == "cos(@)" -> {
                if (constant < -1 || constant > 1) return SolveResult(variable, emptyList(), "inverse-cos", "Sin solución real")
                val a = acos(constant) * unitFactor
                SolveResult(variable, listOf(Solution.Approx(a), Solution.Approx(-a)), "inverse-cos", "Soluciones en el periodo principal")
            }
            f == "tan(@)" -> {
                val a = atan(constant) * unitFactor
                SolveResult(variable, listOf(Solution.Approx(a)), "inverse-tan", "Solución principal")
            }
            // polynomial power: @^n = c  and  @^n = -c (odd)   e.g. x^3=27, x^2=16
            Regex("^@\\^(\\d+)$").matches(f) -> {
                val n = f.substringAfter('^').toInt()
                when {
                    constant < 0 && n % 2 == 0 -> SolveResult(variable, emptyList(), "inverse-power", "Sin solución real")
                    constant < 0 -> SolveResult(variable, listOf(Solution.Approx(-Math.pow(-constant, 1.0 / n))), "inverse-power")
                    else -> {
                        val r = Math.pow(constant, 1.0 / n)
                        val isPerfect = abs(r - Math.rint(r)) < 1e-9 && abs(Math.pow(Math.rint(r), n.toDouble()) - constant) < 1e-9
                        val positive = if (isPerfect) Solution.Exact(formatReal(BigDecimal(Math.rint(r).toLong()))) else Solution.Approx(r)
                        if (n % 2 == 0) {
                            val negative = if (isPerfect) Solution.Exact("-" + formatReal(BigDecimal(Math.rint(r).toLong()))) else Solution.Approx(-r)
                            SolveResult(variable, listOf(positive, negative), "inverse-power")
                        } else {
                            SolveResult(variable, listOf(positive), "inverse-power")
                        }
                    }
                }
            }
            // bare linear @ = c
            f == "@" -> SolveResult(variable, listOf(Solution.Approx(constant)), "trivial")
            else -> null
        }
    }

    // ------------------------------------------------------------------ numeric path

    private fun numericRoots(f: (Double) -> Double?, from: Double, to: Double): List<Double> {
        val samples = 8000
        val step = (to - from) / samples
        val roots = ArrayList<Double>()
        var prevX = from
        var prevY = f(prevX)
        if (prevY != null && abs(prevY) < 1e-12) roots.add(prevX)
        for (i in 1..samples) {
            val x = from + i * step
            val y = f(x) ?: continue
            if (prevY != null && y != 0.0 && prevY != 0.0 && ((prevY < 0 && y > 0) || (prevY > 0 && y < 0))) {
                bisect(f, prevX, x)?.let { roots.add(it) }
            } else if (y == 0.0) {
                roots.add(x)
            }
            prevX = x
            prevY = y
        }
        return roots
    }

    private fun bisect(f: (Double) -> Double?, a0: Double, b0: Double): Double? {
        var a = a0
        var b = b0
        var fa = f(a) ?: return null
        var fb = f(b) ?: return null
        if (fa == 0.0) return a
        if (fb == 0.0) return b
        if ((fa < 0) == (fb < 0)) return null
        repeat(200) {
            val m = (a + b) / 2.0
            val fm = f(m) ?: return null
            if (abs(fm) < 1e-15 || abs(b - a) < 1e-15) return m
            if ((fm < 0) == (fa < 0)) { a = m; fa = fm } else { b = m; fb = fm }
        }
        return (a + b) / 2.0
    }

    private fun dedupe(values: List<Double>): List<Double> {
        val out = ArrayList<Double>()
        for (v in values.sorted()) {
            if (out.isEmpty() || abs(out.last() - v) > 1e-6 * maxOf(1.0, abs(v))) out.add(v)
        }
        return out
    }

    private companion object {
        val MC: MathContext = MathContext(30, RoundingMode.HALF_EVEN)
    }
}

/** Number-theory helpers used by several screens (fractions, GCD/LCM, primes, DMS). */
object NumberTheory {
    fun gcd(a: Long, b: Long): Long {
        var x = abs(a); var y = abs(b)
        while (y != 0L) { val t = x % y; x = y; y = t }
        return x
    }

    fun lcm(a: Long, b: Long): Long = if (a == 0L || b == 0L) 0 else abs(a / gcd(a, b) * b)

    fun isPrime(n: Long): Boolean {
        if (n < 2) return false
        if (n % 2 == 0L) return n == 2L
        var d = 3L
        while (d * d <= n) { if (n % d == 0L) return false; d += 2 }
        return true
    }

    /** Prime factorisation with multiplicities (`60` -> `[2, 2, 3, 5]`). */
    fun factors(n: Long): List<Long> {
        if (n == 0L) return emptyList()
        var v = abs(n)
        val out = ArrayList<Long>()
        var d = 2L
        while (d * d <= v) {
            while (v % d == 0L) {
                out.add(d)
                v /= d
            }
            d++
        }
        if (v > 1L) out.add(v)
        return out
    }

    /** All divisors (unsorted semantics kept for compatibility: ascending). */
    fun divisors(n: Long): List<Long> {
        if (n == 0L) return emptyList()
        val v = abs(n)
        val out = ArrayList<Long>()
        var d = 1L
        while (d * d <= v) {
            if (v % d == 0L) { out.add(d); if (d != v / d) out.add(v / d) }
            d++
        }
        return out.sorted()
    }

    data class Fraction(val numerator: Long, val denominator: Long) {
        fun reduced(): Fraction {
            val g = gcd(numerator, denominator).coerceAtLeast(1)
            val sign = if (denominator < 0) -1 else 1
            return Fraction(sign * numerator / g, sign * denominator / g)
        }
        override fun toString(): String {
            val r = reduced()
            return if (r.denominator == 1L) r.numerator.toString() else "${r.numerator}/${r.denominator}"
        }
        fun toDouble(): Double = numerator.toDouble() / denominator
    }

    fun parseFraction(text: String): Fraction {
        val t = text.trim().replace('−', '-')
        val parts = t.split('/')
        return when (parts.size) {
            1 -> Fraction(parts[0].trim().toLong(), 1)
            2 -> {
                val d = parts[1].trim().toLong()
                if (d == 0L) throw CalcException(CalcErrorKind.DIVISION_BY_ZERO, "Denominador cero")
                Fraction(parts[0].trim().toLong(), d)
            }
            else -> throw CalcException(CalcErrorKind.SYNTAX, "Fracción no válida")
        }
    }

    fun toDms(degrees: Double): Triple<Int, Int, Double> {
        val sgn = if (degrees < 0) -1 else 1
        val a = abs(degrees)
        val d = floor(a).toInt()
        val mFull = (a - d) * 60.0
        val m = floor(mFull).toInt()
        val s = (mFull - m) * 60.0
        return Triple(sgn * d, m, s)
    }

    fun fromDms(d: Int, m: Int, s: Double): Double {
        val sgn = if (d < 0) -1.0 else 1.0
        return sgn * (abs(d) + m / 60.0 + s / 3600.0)
    }
}
