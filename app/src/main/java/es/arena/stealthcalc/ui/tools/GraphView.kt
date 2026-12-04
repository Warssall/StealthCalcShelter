/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Interactive function plotter. Pure Canvas rendering (no third-party libraries): grid, axes with
 * adaptive tick labels, asymptote markers, multi-expression support, pinch zoom and dragging.
 */
package es.arena.stealthcalc.ui.tools

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import es.arena.stealthcalc.calculator.GraphMath
import es.arena.stealthcalc.calculator.GraphSample
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.withAlpha
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class GraphView(context: Context, private val palette: AppColors) : android.view.View(context) {

    fun interface OnWindowChanged {
        fun onChanged(xMin: Double, xMax: Double, yMin: Double, yMax: Double)
    }

    private var expressions: List<String> = emptyList()
    private var samples: List<GraphSample> = emptyList()
    private var xMin = -10.0
    private var xMax = 10.0
    private var yMin = -10.0
    private var yMax = 10.0
    private var autoFitY = true
    private var error: String? = null
    var hapticsEnabled = true

    var onWindowChanged: OnWindowChanged? = null

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.6f }
    private val curvePaints = (0 until 4).map { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    } }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * resources.displayMetrics.scaledDensity
    }
    private val asymptotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val plotPath = Path()
    private val clipRect = RectF()

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = 1.0 / detector.scaleFactor.toDouble()
            val fx = (detector.focusX / width).toDouble().coerceIn(0.0, 1.0)
            val cx = xMin + fx * (xMax - xMin)
            xMin = cx - (cx - xMin) * factor
            xMax = cx + (xMax - cx) * factor
            if (!autoFitY) {
                val cy = yMax - (detector.focusY / height).toDouble() * (yMax - yMin)
                yMin = cy - (cy - yMin) * factor
                yMax = cy + (yMax - cy) * factor
            }
            refresh(keepWindow = true)
            return true
        }
    })

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaler.isInProgress) return false
            val spanX = xMax - xMin
            val spanY = yMax - yMin
            val shiftX = dx / width * spanX
            val shiftY = dy / height * spanY
            xMin -= shiftX; xMax -= shiftX
            if (autoFitY) { yMin += shiftY; yMax += shiftY }
            refresh(keepWindow = true)
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            resetToDefault()
            performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
            return true
        }
    })

    init {
        isClickable = true
        setBackgroundColor(Color.TRANSPARENT)
        updatePaints()
    }

    fun updatePaints() {
        gridPaint.color = withAlpha(palette.textPrimary, if (palette.dark) 0.08f else 0.06f)
        zeroPaint.color = withAlpha(palette.textPrimary, if (palette.dark) 0.4f else 0.3f)
        labelPaint.color = palette.textTertiary
        asymptotePaint.color = withAlpha(palette.warning, 0.5f)
        curvePaints.forEachIndexed { i, p ->
            p.color = if (i == 0) palette.accent else palette.chartPalette.getOrElse(i) { palette.accent }
        }
        invalidate()
    }

    fun setExpressions(list: List<String>) {
        expressions = list
        error = null
        recalc(keepWindow = false)
    }

    fun resetToDefault() {
        xMin = -10.0; xMax = 10.0; yMin = -10.0; yMax = 10.0; autoFitY = true
        recalc(keepWindow = false)
    }

    fun setWindow(x0: Double, x1: Double, y0: Double? = null, y1: Double? = null) {
        xMin = x0; xMax = x1
        if (y0 != null && y1 != null) { yMin = y0; yMax = y1; autoFitY = false } else autoFitY = true
        recalc(keepWindow = true)
    }

    private fun recalc(keepWindow: Boolean) {
        if (expressions.isEmpty()) {
            error = null
            samples = emptyList()
            invalidate()
            return
        }
        samples = try {
            GraphMath.sampleAll(expressions, xMin, xMax, 480)
        } catch (e: Exception) {
            error = e.message ?: "Expresión no válida"
            emptyList()
        }
        if (samples.isNotEmpty() && autoFitY) {
            var lo = samples.minOf { it.yMin }
            var hi = samples.maxOf { it.yMax }
            if (!lo.isFinite() || !hi.isFinite()) { lo = -10.0; hi = 10.0 }
            if (hi - lo < 1e-9) { lo -= 1; hi += 1 }
            yMin = lo
            yMax = hi
        }
        if (!keepWindow) error = null
        invalidate()
        onWindowChanged?.onChanged(xMin, xMax, yMin, yMax)
    }

    private fun refresh(keepWindow: Boolean) = recalc(keepWindow)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        gesture.onTouchEvent(event)
        return true
    }

    private fun toScreenX(x: Double): Float = ((x - xMin) / (xMax - xMin) * width).toFloat()
    private fun toScreenY(y: Double): Float = (height - (y - yMin) / (yMax - yMin) * height).toFloat()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        drawGrid(canvas, w, h)

        if (error != null) {
            val errPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.danger
                textSize = 13f * resources.displayMetrics.scaledDensity
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(error!!, w / 2, h / 2, errPaint)
            return
        }
        if (samples.isEmpty()) {
            val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.textTertiary
                textSize = 12f * resources.displayMetrics.scaledDensity
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Escribe una función para dibujarla", w / 2, h / 2, hintPaint)
            return
        }

        clipRect.set(0f, 0f, w, h)
        canvas.save()
        canvas.clipRect(clipRect)
        samples.forEachIndexed { index, sample ->
            val paint = curvePaints[min(index, curvePaints.size - 1)]
            for (a in sample.asymptotes) {
                val sx = toScreenX(a)
                if (sx in 0f..w) canvas.drawLine(sx, 0f, sx, h, asymptotePaint)
            }
            plotPath.reset()
            var penDown = false
            var prevY = 0f
            for (pt in sample.points) {
                if (!pt.defined || !pt.x.isFinite() || !pt.y.isFinite()) {
                    penDown = false
                    continue
                }
                val sx = toScreenX(pt.x)
                val sy = toScreenY(pt.y)
                if (sy < -h || sy > 2 * h) { penDown = false; continue }
                if (!penDown) {
                    plotPath.moveTo(sx, sy)
                    penDown = true
                } else {
                    // Detect vertical jumps (poles) and avoid drawing a fake connecting segment.
                    if (abs(sy - prevY) > h * 1.6f) {
                        plotPath.moveTo(sx, sy)
                    } else {
                        plotPath.lineTo(sx, sy)
                    }
                }
                prevY = sy
            }
            canvas.drawPath(plotPath, paint)
        }
        canvas.restore()
    }

    private fun drawGrid(canvas: Canvas, w: Float, h: Float) {
        val stepX = niceStep((xMax - xMin) / 5)
        val stepY = niceStep((yMax - yMin) / 5)
        var gx = floor(xMin / stepX) * stepX
        while (gx <= xMax) {
            val sx = toScreenX(gx)
            canvas.drawLine(sx, 0f, sx, h, gridPaint)
            if (abs(gx) > 1e-12) {
                canvas.drawText(formatTick(gx), sx + 2f, (toScreenY(0.0).coerceIn(0f, h) - 4f), labelPaint)
            }
            gx += stepX
        }
        var gy = floor(yMin / stepY) * stepY
        while (gy <= yMax) {
            val sy = toScreenY(gy)
            canvas.drawLine(0f, sy, w, sy, gridPaint)
            if (abs(gy) > 1e-12) {
                canvas.drawText(formatTick(gy), 3f, sy - 3f, labelPaint)
            }
            gy += stepY
        }
        // axes
        val y0 = toScreenY(0.0).coerceIn(0f, h)
        val x0 = toScreenX(0.0).coerceIn(0f, w)
        if (xMin <= 0 && xMax >= 0) canvas.drawLine(x0, 0f, x0, h, zeroPaint)
        if (yMin <= 0 && yMax >= 0) canvas.drawLine(0f, y0, w, y0, zeroPaint)
    }

    private fun niceStep(raw: Double): Double {
        if (raw <= 0 || !raw.isFinite()) return 1.0
        val exponent = floor(log10(raw))
        val base = 10.0.pow(exponent)
        val f = raw / base
        val nice = when {
            f <= 1.0 -> 1.0
            f <= 2.0 -> 2.0
            f <= 5.0 -> 5.0
            else -> 10.0
        }
        return nice * base
    }

    private fun formatTick(v: Double): String {
        if (abs(v) >= 1e5) return String.format(java.util.Locale.US, "%.1e", v)
        val rounded = (v * 1000).roundToInt() / 1000.0
        return if (rounded % 1.0 == 0.0) rounded.toLong().toString()
        else String.format(java.util.Locale.US, "%.2f", rounded)
    }

    companion object {
        fun defaultWindow(): Triple<Double, Double, Double> = Triple(-10.0, 10.0, 10.0)
    }
}
