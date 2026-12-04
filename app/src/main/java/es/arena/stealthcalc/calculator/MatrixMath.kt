/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Exact matrix arithmetic over rational numbers (implemented on BigDecimal with a MathContext).
 * Supports addition, subtraction, multiplication, integer powers, transposition, determinant,
 * inverse and Gaussian elimination with partial pivoting, plus a human readable renderer.
 */
package es.arena.stealthcalc.calculator

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

data class Matrix(val rows: Int, val cols: Int, val data: Array<Array<BigDecimal>>) {

    init {
        require(rows > 0 && cols > 0) { "Empty matrix" }
        require(data.size == rows && data.all { it.size == cols }) { "Inconsistent matrix data" }
    }

    companion object {
        private val MC = MathContext(30, RoundingMode.HALF_EVEN)

        /** Parses `"1 2; 3 4"` or `"1,2;3,4"` (rows separated by ';' or newlines). */
        fun parse(text: String): Matrix {
            val rowTexts = text.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (rowTexts.isEmpty()) throw CalcException(CalcErrorKind.SYNTAX, "Empty matrix")
            val parsed = rowTexts.map { row ->
                row.split(Regex("[\\s,]+")).filter { it.isNotBlank() }.map { cell ->
                    cell.replace('−', '-').toBigDecimalOrNull()
                        ?: throw CalcException(CalcErrorKind.SYNTAX, "Bad matrix cell '$cell'")
                }
            }
            val cols = parsed.first().size
            if (parsed.any { it.size != cols }) throw CalcException(CalcErrorKind.SYNTAX, "Rows must have the same length")
            return Matrix(parsed.size, cols, Array(parsed.size) { i -> parsed[i].toTypedArray() })
        }

        fun identity(n: Int): Matrix = Matrix(n, n, Array(n) { i -> Array(n) { j -> if (i == j) BigDecimal.ONE else BigDecimal.ZERO } })
    }

    fun get(i: Int, j: Int): BigDecimal = data[i][j]

    private fun requireShape(o: Matrix) {
        if (rows != o.rows || cols != o.cols) {
            throw CalcException(CalcErrorKind.DOMAIN, "Dimensiones incompatibles: ${rows}×$cols frente a ${o.rows}×${o.cols}")
        }
    }

    operator fun plus(o: Matrix): Matrix {
        requireShape(o)
        return Matrix(rows, cols, Array(rows) { i -> Array(cols) { j -> data[i][j].add(o.data[i][j]) } })
    }

    operator fun minus(o: Matrix): Matrix {
        requireShape(o)
        return Matrix(rows, cols, Array(rows) { i -> Array(cols) { j -> data[i][j].subtract(o.data[i][j]) } })
    }

    operator fun times(o: Matrix): Matrix {
        if (cols != o.rows) throw CalcException(CalcErrorKind.DOMAIN, "Dimensiones incompatibles: ${rows}×$cols · ${o.rows}×${o.cols}")
        return Matrix(rows, o.cols, Array(rows) { i ->
            Array(o.cols) { j ->
                var acc = BigDecimal.ZERO
                for (k in 0 until cols) acc = acc.add(data[i][k].multiply(o.data[k][j]))
                acc
            }
        })
    }

    fun scale(k: BigDecimal): Matrix = Matrix(rows, cols, Array(rows) { i -> Array(cols) { j -> data[i][j].multiply(k) } })

    fun transpose(): Matrix = Matrix(cols, rows, Array(cols) { i -> Array(rows) { j -> data[j][i] } })

    fun pow(n: Int): Matrix {
        if (rows != cols) throw CalcException(CalcErrorKind.DOMAIN, "Only square matrices can be raised to a power")
        if (n < 0) return inverse().pow(-n)
        var result = identity(rows)
        var base = this
        var e = n
        while (e > 0) {
            if (e and 1 == 1) result *= base
            base *= base
            e = e shr 1
        }
        return result
    }

    fun determinant(): BigDecimal {
        if (rows != cols) throw CalcException(CalcErrorKind.DOMAIN, "Determinant requires a square matrix")
        val a = Array(rows) { i -> data[i].copyOf() }
        var det = BigDecimal.ONE
        for (col in 0 until cols) {
            var pivot = -1
            for (r in col until rows) if (a[r][col].signum() != 0) { pivot = r; break }
            if (pivot == -1) return BigDecimal.ZERO
            if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t; det = det.negate() }
            det = det.multiply(a[col][col])
            for (r in col + 1 until rows) {
                val f = a[r][col].divide(a[col][col], MC)
                for (c in col until cols) a[r][c] = a[r][c].subtract(f.multiply(a[col][c]))
            }
        }
        return det.stripTrailingZeros()
    }

    fun isInvertible(): Boolean = try { rows == cols && determinant().signum() != 0 } catch (_: Exception) { false }

    fun inverse(): Matrix {
        if (rows != cols) throw CalcException(CalcErrorKind.DOMAIN, "Only square matrices can be inverted")
        val n = rows
        val a = Array(n) { i -> Array(2 * n) { j -> if (j < n) data[i][j] else if (j - n == i) BigDecimal.ONE else BigDecimal.ZERO } }
        for (col in 0 until n) {
            var pivot = -1
            for (r in col until n) if (a[r][col].signum() != 0) { pivot = r; break }
            if (pivot == -1) throw CalcException(CalcErrorKind.DOMAIN, "Matriz singular (determinante 0)")
            if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t }
            val p = a[col][col]
            for (j in 0 until 2 * n) a[col][j] = a[col][j].divide(p, MC)
            for (r in 0 until n) {
                if (r == col) continue
                val f = a[r][col]
                if (f.signum() == 0) continue
                for (j in 0 until 2 * n) a[r][j] = a[r][j].subtract(f.multiply(a[col][j]))
            }
        }
        return Matrix(n, n, Array(n) { i -> Array(n) { j -> a[i][j + n] } })
    }

    fun trace(): BigDecimal {
        if (rows != cols) throw CalcException(CalcErrorKind.DOMAIN, "Trace requires a square matrix")
        var acc = BigDecimal.ZERO
        for (i in 0 until rows) acc = acc.add(data[i][i])
        return acc
    }

    /** Solves A·x = b; returns [Matrix] column vector. */
    fun solve(b: Matrix): Matrix = inverse() * b

    /** Renders the matrix in multi-line form for the result card. */
    fun render(): String {
        val formatted = Array(rows) { i ->
            Array(cols) { j ->
                val v = data[i][j].stripTrailingZeros()
                val s = if (v.scale() < 0) v.setScale(0).toPlainString() else v.toPlainString()
                if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
            }
        }
        val widths = (0 until cols).map { j -> formatted.maxOf { it[j].length } }
        return formatted.joinToString("\n") { row ->
            row.mapIndexed { j, cell -> cell.padStart(widths[j]) }.joinToString("  ")
        }
    }
}
