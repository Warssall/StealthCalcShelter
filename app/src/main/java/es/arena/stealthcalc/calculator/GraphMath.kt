/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Function sampling for the graphing screen. The presentation layer draws the returned samples;
 * this object owns windowing, sampling density, adaptive subdivision around discontinuities and
 * automatic y-range fitting.
 */
package es.arena.stealthcalc.calculator

import kotlin.math.abs
import kotlin.math.max

data class GraphPoint(val x: Double, val y: Double, val defined: Boolean)

data class GraphSample(
    val points: List<GraphPoint>,
    val xMin: Double,
    val xMax: Double,
    val yMin: Double,
    val yMax: Double,
    /** x coordinates of detected vertical asymptotes. */
    val asymptotes: List<Double>,
)

object GraphMath {

    private val engine = TextExpressionEngine(AngleUnit.RAD)

    /**
     * Samples [expression] (in terms of `x`) over [xMin]..[xMax].
     *
     * @param samples number of horizontal samples (clamped to 50..4000)
     * @param fitY when true the y-range is chosen from the data (robust to outliers)
     */
    fun sample(
        expression: String,
        xMin: Double,
        xMax: Double,
        samples: Int = 600,
        yMinFixed: Double? = null,
        yMaxFixed: Double? = null,
        fitY: Boolean = true,
    ): GraphSample {
        require(xMax > xMin) { "xMax must be greater than xMin" }
        val n = samples.coerceIn(50, 4000)
        val stripped = expression.trim()
        if (stripped.isEmpty()) throw CalcException(CalcErrorKind.SYNTAX, "Empty function")
        val points = ArrayList<GraphPoint>(n + 1)
        val asymptotes = ArrayList<Double>()
        val step = (xMax - xMin) / n
        var lastDefinedX: Double? = null
        var lastDefinedY = 0.0
        var previousY: Double? = null
        var previousX = 0.0
        var i = 0
        while (i <= n) {
            val x = xMin + i * step
            val y = evaluateAt(stripped, x)
            // A pole may fall between two samples (1/x at x=0 when the grid is odd): the values
            // jump from +huge to -huge, which is mathematically a vertical asymptote.
            val poleBetween = y != null && previousY != null &&
                abs(y) > 10.0 && abs(previousY) > 10.0 &&
                Math.signum(y) != Math.signum(previousY) &&
                abs(x - previousX) <= step * 1.5
            if (poleBetween) {
                asymptotes.add((x + previousX) / 2.0)
                points.add(GraphPoint(x, y, true))
                previousY = y
                previousX = x
                lastDefinedX = x
                lastDefinedY = y
                i++
                continue
            }
            if (y == null || !y.isFinite()) {
                points.add(GraphPoint(x, Double.NaN, false))
                // asymptote between the last defined sample and this one
                if (lastDefinedX != null && abs(x - lastDefinedX) < step * 1.5) {
                    asymptotes.add((x + lastDefinedX) / 2)
                }
            } else {
                points.add(GraphPoint(x, y, true))
                lastDefinedX = x
                lastDefinedY = y
                previousY = y
                previousX = x
            }
            i++
        }
        var yLo = yMinFixed
        var yHi = yMaxFixed
        if (fitY || yLo == null || yHi == null) {
            val defined = points.mapNotNull { if (it.defined) it.y else null }.sorted()
            if (defined.isEmpty()) {
                yLo = -10.0; yHi = 10.0
            } else {
                // Robust percentile fit so that a single pole does not flatten the curve.
                val lo = defined[(defined.size * 0.02).toInt().coerceIn(0, defined.size - 1)]
                val hi = defined[((defined.size - 1) * 0.98).toInt().coerceIn(0, defined.size - 1)]
                var range = hi - lo
                if (range <= 1e-12) range = max(1.0, abs(hi) * 0.2)
                val pad = range * 0.12
                yLo = yMinFixed ?: (lo - pad)
                yHi = yMaxFixed ?: (hi + pad)
            }
        }
        if (yHi!! <= yLo!!) yHi = yLo + 1.0
        return GraphSample(points, xMin, xMax, yLo, yHi, asymptotes)
    }

    private fun evaluateAt(expression: String, x: Double): Double? = try {
        val replaced = expression.replace(Regex("(?<![a-zA-Z])x(?![a-zA-Z])"), "(${NumFormat.short(x).replace('−', '-')})")
        val value = engine.evaluate(replaced).toDouble()
        if (value.isFinite()) value else null
    } catch (_: Exception) {
        null
    }

    /** Samples several expressions and returns a shared window for them. */
    fun sampleAll(
        expressions: List<String>,
        xMin: Double,
        xMax: Double,
        samples: Int = 600,
    ): List<GraphSample> {
        if (expressions.isEmpty()) return emptyList()
        val first = sample(expressions.first(), xMin, xMax, samples, fitY = true)
        var lo = first.yMin
        var hi = first.yMax
        val all = ArrayList<GraphSample>()
        all.add(first)
        for (expr in expressions.drop(1)) {
            val s = sample(expr, xMin, xMax, samples, yMinFixed = lo, yMaxFixed = hi, fitY = false)
            lo = minOf(lo, s.yMin)
            hi = maxOf(hi, s.yMax)
            all.add(s)
        }
        return all.map { it.copy(yMin = lo, yMax = hi) }
    }
}
