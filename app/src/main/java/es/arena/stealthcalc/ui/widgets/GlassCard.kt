/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Reusable visual components: glass card, pills, chips, section headers, animated press feedback
 * and vector-free icons drawn with Path/Canvas (no asset files, no runtime dependencies).
 */
package es.arena.stealthcalc.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.withAlpha

/** Rounded translucent panel with a hairline border and a soft inner highlight. */
class GlassCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    radiusDp: Float = 24f,
) : FrameLayout(context, attrs) {

    var colors: AppColors? = null
        private set

    fun setCardColors(value: AppColors) {
        colors = value
        applyColors()
    }

    var radius: Float = radiusDp
        set(value) { field = value; applyColors() }

    var elevated: Boolean = false
        set(value) { field = value; applyColors() }

    init {
        clipToPadding = false
        setWillNotDraw(false)
    }

    private fun applyColors() {
        val c = colors ?: return
        val top = if (elevated) c.surfaceAlt else c.glassTop
        val bottom = if (elevated) c.surface else c.glassBottom
        val bg = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))
        bg.cornerRadius = radius * resources.displayMetrics.density
        bg.setStroke((1f * resources.displayMetrics.density).toInt().coerceAtLeast(1), c.glassBorder)
        background = bg
        if (elevated) {
            val d = resources.displayMetrics.density
            elevation = 6f * d
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                outlineAmbientShadowColor = withAlpha(Color.BLACK, 0.18f)
                outlineSpotShadowColor = withAlpha(Color.BLACK, 0.22f)
            }
        }
        invalidate()
    }
}

/** Simple pill/chip with selectable state. */
class ChipView @JvmOverloads constructor(
    context: Context,
    val label: String,
    attrs: AttributeSet? = null,
) : TextView(context, attrs) {

    var colors: AppColors? = null
        private set

    fun setChipColors(value: AppColors) {
        colors = value
        refresh()
    }

    private var isChosen: Boolean = false

    init {
        text = label
        gravity = Gravity.CENTER
        typeface = es.arena.stealthcalc.design.Type.body()
        textSize = 13f
        val d = resources.displayMetrics.density
        setPadding((14 * d).toInt(), (7 * d).toInt(), (14 * d).toInt(), (7 * d).toInt())
        isClickable = true
        isFocusable = true
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        isChosen = selected
        refresh()
    }

    fun setChosen(selected: Boolean) {
        isChosen = selected
        refresh()
    }

    fun refresh() {
        val c = colors ?: return
        val bg = GradientDrawable()
        bg.cornerRadius = 999f
        if (isChosen) {
            bg.setColor(withAlpha(c.accent, 0.18f))
            bg.setStroke((1.2f * resources.displayMetrics.density).toInt().coerceAtLeast(1), withAlpha(c.accent, 0.55f))
            setTextColor(c.accent)
        } else {
            bg.setColor(withAlpha(c.textPrimary, if (c.dark) 0.06f else 0.04f))
            bg.setStroke((1f * resources.displayMetrics.density).toInt(), c.outline)
            setTextColor(c.textSecondary)
        }
        background = bg
    }

}

/** Section title with optional accent dot. */
class SectionHeader @JvmOverloads constructor(
    context: Context,
    title: String,
    private val dotColor: Int = 0,
) : LinearLayout(context) {

    private val dot = View(context)
    private val label = TextView(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val d = resources.displayMetrics.density
        dot.layoutParams = LayoutParams((6 * d).toInt(), (6 * d).toInt()).apply {
            marginEnd = (8 * d).toInt()
        }
        addView(dot)
        label.text = title.uppercase()
        label.letterSpacing = 0.12f
        label.textSize = 11.5f
        label.typeface = es.arena.stealthcalc.design.Type.title()
        addView(label)
        setPadding((2 * d).toInt(), (6 * d).toInt(), 0, (6 * d).toInt())
    }

    fun bind(colors: AppColors) {
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (dotColor != 0) dotColor else colors.accent)
        }
        label.setTextColor(colors.textTertiary)
    }
}

/**
 * Vector-free icon set. Icons are drawn with paths so the APK stays tiny and every icon scales
 * crisply; `kind` selects the glyph.
 */
enum class IconKind {
    CALCULATOR, HISTORY, APPS, SHIELD, SETTINGS, MENU, BACK, CLOSE, ADD, DELETE, COPY, PIN,
    MEMORY, UNITS, EQUATIONS, MATRIX, GRAPH, FRACTIONS, SEARCH, CHECK, WARNING, LOCK, UNLOCK,
    SHIELD_CHECK, FREEZE, PLAY, STAR, FOLDER, INFO, EDIT, DOWNLOAD, CHART, CONSTANTS, GRID, LIST,
    KEYPAD, MORE, PALETTE, TEXT, BUG
}

class IconView @JvmOverloads constructor(
    context: Context,
    var kind: IconKind = IconKind.CALCULATOR,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var tint: Int = Color.WHITE
        set(value) { field = value; paint.color = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val rect = RectF()

    fun setIcon(k: IconKind) {
        kind = k
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        val pad = s * 0.18f
        val left = (width - s) / 2 + pad
        val top = (height - s) / 2 + pad
        val r = RectF(left, top, left + s - 2 * pad, top + s - 2 * pad)
        paint.color = tint
        fillPaint.color = tint
        path.reset()
        when (kind) {
            IconKind.CALCULATOR -> {
                canvas.drawRoundRect(r, s * 0.12f, s * 0.12f, paint)
                val inner = RectF(r.left + r.width() * 0.18f, r.top + r.height() * 0.12f, r.right - r.width() * 0.18f, r.top + r.height() * 0.34f)
                canvas.drawRoundRect(inner, s * 0.04f, s * 0.04f, paint)
                for (i in 0..2) for (j in 0..1) {
                    val cx = r.left + r.width() * (0.24f + 0.26f * j)
                    val cy = r.top + r.height() * (0.5f + 0.19f * i)
                    canvas.drawCircle(cx, cy, s * 0.035f, fillPaint)
                }
            }
            IconKind.HISTORY -> {
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, paint)
                canvas.drawLine(r.centerX(), r.centerY(), r.centerX(), r.top + r.height() * 0.26f, paint)
                canvas.drawLine(r.centerX(), r.centerY(), r.centerX() + r.width() * 0.24f, r.centerY(), paint)
            }
            IconKind.APPS -> {
                for (i in 0..1) for (j in 0..1) {
                    val rr = RectF(
                        r.left + i * (r.width() / 2 + s * 0.04f) - (if (i == 0) 0f else s * 0.02f),
                        r.top + j * (r.height() / 2 + s * 0.04f) - (if (j == 0) 0f else s * 0.02f),
                        0f, 0f
                    )
                    rr.right = rr.left + r.width() / 2 - s * 0.06f
                    rr.bottom = rr.top + r.height() / 2 - s * 0.06f
                    canvas.drawRoundRect(rr, s * 0.08f, s * 0.08f, paint)
                }
            }
            IconKind.SHIELD, IconKind.SHIELD_CHECK -> {
                path.moveTo(r.left, r.top + r.height() * 0.18f)
                path.lineTo(r.centerX(), r.top)
                path.lineTo(r.right, r.top + r.height() * 0.18f)
                path.lineTo(r.right - r.width() * 0.1f, r.centerY() + r.height() * 0.25f)
                path.lineTo(r.centerX(), r.bottom)
                path.lineTo(r.left + r.width() * 0.1f, r.centerY() + r.height() * 0.25f)
                path.close()
                canvas.drawPath(path, paint)
                if (kind == IconKind.SHIELD_CHECK) {
                    canvas.drawLine(r.left + r.width() * 0.3f, r.centerY(), r.centerX() - s * 0.02f, r.centerY() + r.height() * 0.16f, paint)
                    canvas.drawLine(r.centerX() - s * 0.02f, r.centerY() + r.height() * 0.16f, r.right - r.width() * 0.22f, r.centerY() - r.height() * 0.18f, paint)
                }
            }
            IconKind.SETTINGS -> {
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() * 0.22f, paint)
                for (k in 0 until 8) {
                    val a = k * Math.PI / 4
                    val x1 = r.centerX() + (r.width() * 0.22f) * kotlin.math.cos(a).toFloat()
                    val y1 = r.centerY() + (r.width() * 0.22f) * kotlin.math.sin(a).toFloat()
                    val x2 = r.centerX() + (r.width() * 0.44f) * kotlin.math.cos(a).toFloat()
                    val y2 = r.centerY() + (r.width() * 0.44f) * kotlin.math.sin(a).toFloat()
                    canvas.drawLine(x1, y1, x2, y2, paint)
                }
            }
            IconKind.MENU -> {
                for (i in 0..2) canvas.drawLine(r.left, r.top + r.height() * (0.22f + 0.28f * i), r.right, r.top + r.height() * (0.22f + 0.28f * i), paint)
            }
            IconKind.BACK -> {
                canvas.drawLine(r.centerX() + r.width() * 0.1f, r.top, r.left, r.centerY(), paint)
                canvas.drawLine(r.left, r.centerY(), r.centerX() + r.width() * 0.1f, r.bottom, paint)
            }
            IconKind.CLOSE -> {
                canvas.drawLine(r.left, r.top, r.right, r.bottom, paint)
                canvas.drawLine(r.right, r.top, r.left, r.bottom, paint)
            }
            IconKind.ADD -> {
                canvas.drawLine(r.left, r.centerY(), r.right, r.centerY(), paint)
                canvas.drawLine(r.centerX(), r.top, r.centerX(), r.bottom, paint)
            }
            IconKind.DELETE -> {
                canvas.drawRoundRect(RectF(r.left + r.width() * 0.18f, r.top + r.height() * 0.28f, r.right - r.width() * 0.18f, r.bottom), s * 0.04f, s * 0.04f, paint)
                canvas.drawLine(r.left + r.width() * 0.05f, r.top + r.height() * 0.2f, r.right - r.width() * 0.05f, r.top + r.height() * 0.2f, paint)
                canvas.drawLine(r.centerX() - r.width() * 0.12f, r.top, r.centerX() + r.width() * 0.12f, r.top, paint)
            }
            IconKind.COPY -> {
                canvas.drawRoundRect(RectF(r.left, r.top + r.height() * 0.18f, r.right - r.width() * 0.2f, r.bottom), s * 0.05f, s * 0.05f, paint)
                canvas.drawRoundRect(RectF(r.left + r.width() * 0.2f, r.top, r.right, r.bottom - r.height() * 0.18f), s * 0.05f, s * 0.05f, paint)
            }
            IconKind.SEARCH -> {
                canvas.drawCircle(r.centerX() - r.width() * 0.08f, r.centerY() - r.height() * 0.08f, r.width() * 0.3f, paint)
                canvas.drawLine(r.centerX() + r.width() * 0.14f, r.centerY() + r.height() * 0.14f, r.right, r.bottom, paint)
            }
            IconKind.CHECK -> {
                canvas.drawLine(r.left + r.width() * 0.1f, r.centerY(), r.centerX() - s * 0.03f, r.bottom - r.height() * 0.2f, paint)
                canvas.drawLine(r.centerX() - s * 0.03f, r.bottom - r.height() * 0.2f, r.right - r.width() * 0.06f, r.top + r.height() * 0.2f, paint)
            }
            IconKind.WARNING -> {
                path.moveTo(r.centerX(), r.top)
                path.lineTo(r.right, r.bottom)
                path.lineTo(r.left, r.bottom)
                path.close()
                canvas.drawPath(path, paint)
                canvas.drawLine(r.centerX(), r.top + r.height() * 0.35f, r.centerX(), r.top + r.height() * 0.62f, paint)
                canvas.drawCircle(r.centerX(), r.top + r.height() * 0.78f, s * 0.02f, fillPaint)
            }
            IconKind.LOCK -> {
                canvas.drawRoundRect(RectF(r.left + r.width() * 0.16f, r.centerY() - r.height() * 0.02f, r.right - r.width() * 0.16f, r.bottom), s * 0.05f, s * 0.05f, paint)
                canvas.drawArc(RectF(r.left + r.width() * 0.28f, r.top, r.right - r.width() * 0.28f, r.centerY() + r.height() * 0.14f), 180f, 180f, false, paint)
            }
            IconKind.UNLOCK -> {
                canvas.drawRoundRect(RectF(r.left + r.width() * 0.16f, r.centerY() - r.height() * 0.02f, r.right - r.width() * 0.16f, r.bottom), s * 0.05f, s * 0.05f, paint)
                canvas.drawArc(RectF(r.left + r.width() * 0.28f, r.top, r.right - r.width() * 0.28f, r.centerY() + r.height() * 0.14f), 180f, 120f, false, paint)
            }
            IconKind.FREEZE -> {
                canvas.drawLine(r.centerX(), r.top, r.centerX(), r.bottom, paint)
                canvas.drawLine(r.left, r.centerY(), r.right, r.centerY(), paint)
                canvas.drawLine(r.left + r.width() * 0.18f, r.top + r.height() * 0.18f, r.right - r.width() * 0.18f, r.bottom - r.height() * 0.18f, paint)
                canvas.drawLine(r.right - r.width() * 0.18f, r.top + r.height() * 0.18f, r.left + r.width() * 0.18f, r.bottom - r.height() * 0.18f, paint)
            }
            IconKind.PLAY -> {
                path.moveTo(r.left + r.width() * 0.18f, r.top)
                path.lineTo(r.right, r.centerY())
                path.lineTo(r.left + r.width() * 0.18f, r.bottom)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            IconKind.STAR -> {
                val cx = r.centerX(); val cy = r.centerY()
                val outer = r.width() * 0.5f; val inner = outer * 0.45f
                for (k in 0 until 10) {
                    val rad = if (k % 2 == 0) outer else inner
                    val a = -Math.PI / 2 + k * Math.PI / 5
                    val px = cx + rad * kotlin.math.cos(a).toFloat()
                    val py = cy + rad * kotlin.math.sin(a).toFloat()
                    if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            IconKind.FOLDER -> {
                path.moveTo(r.left, r.top + r.height() * 0.18f)
                path.lineTo(r.centerX() - r.width() * 0.08f, r.top + r.height() * 0.18f)
                path.lineTo(r.centerX(), r.top + r.height() * 0.32f)
                path.lineTo(r.right, r.top + r.height() * 0.32f)
                path.lineTo(r.right, r.bottom)
                path.lineTo(r.left, r.bottom)
                path.close()
                canvas.drawPath(path, paint)
            }
            IconKind.INFO -> {
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, paint)
                canvas.drawCircle(r.centerX(), r.top + r.height() * 0.3f, s * 0.02f, fillPaint)
                canvas.drawLine(r.centerX(), r.top + r.height() * 0.42f, r.centerX(), r.bottom - r.height() * 0.14f, paint)
            }
            IconKind.EDIT, IconKind.PIN -> {
                path.moveTo(r.left + r.width() * 0.1f, r.bottom - r.height() * 0.1f)
                path.lineTo(r.left + r.width() * 0.18f, r.centerY())
                path.lineTo(r.right - r.width() * 0.15f, r.top + r.height() * 0.12f)
                path.lineTo(r.right - r.width() * 0.02f, r.top + r.height() * 0.28f)
                path.lineTo(r.centerX(), r.bottom - r.height() * 0.12f)
                path.close()
                canvas.drawPath(path, paint)
            }
            IconKind.DOWNLOAD -> {
                canvas.drawLine(r.centerX(), r.top, r.centerX(), r.centerY() + r.height() * 0.1f, paint)
                canvas.drawLine(r.centerX(), r.centerY() + r.height() * 0.1f, r.centerX() - r.width() * 0.2f, r.centerY() - r.height() * 0.1f, paint)
                canvas.drawLine(r.centerX(), r.centerY() + r.height() * 0.1f, r.centerX() + r.width() * 0.2f, r.centerY() - r.height() * 0.1f, paint)
                canvas.drawLine(r.left, r.bottom, r.right, r.bottom, paint)
            }
            IconKind.CHART, IconKind.GRAPH -> {
                canvas.drawLine(r.left, r.top, r.left, r.bottom, paint)
                canvas.drawLine(r.left, r.bottom, r.right, r.bottom, paint)
                path.moveTo(r.left + r.width() * 0.1f, r.bottom - r.height() * 0.3f)
                path.lineTo(r.centerX() - r.width() * 0.1f, r.centerY())
                path.lineTo(r.centerX() + r.width() * 0.15f, r.centerY() + r.height() * 0.16f)
                path.lineTo(r.right - r.width() * 0.02f, r.top + r.height() * 0.2f)
                canvas.drawPath(path, paint)
            }
            IconKind.MEMORY -> {
                canvas.drawRoundRect(RectF(r.left, r.top + r.height() * 0.2f, r.right, r.bottom - r.height() * 0.2f), s * 0.05f, s * 0.05f, paint)
                for (k in 0..2) {
                    canvas.drawLine(r.left + r.width() * (0.2f + 0.3f * k), r.top, r.left + r.width() * (0.2f + 0.3f * k), r.top + r.height() * 0.2f, paint)
                    canvas.drawLine(r.left + r.width() * (0.2f + 0.3f * k), r.bottom - r.height() * 0.2f, r.left + r.width() * (0.2f + 0.3f * k), r.bottom, paint)
                }
            }
            IconKind.UNITS -> {
                canvas.drawLine(r.left, r.top, r.left + r.width() * 0.3f, r.top, paint)
                canvas.drawLine(r.left + r.width() * 0.15f, r.top, r.left + r.width() * 0.15f, r.bottom - r.height() * 0.2f, paint)
                canvas.drawLine(r.right - r.width() * 0.3f, r.bottom, r.right, r.bottom, paint)
                canvas.drawLine(r.right - r.width() * 0.15f, r.bottom, r.right - r.width() * 0.15f, r.top + r.height() * 0.2f, paint)
            }
            IconKind.EQUATIONS -> {
                val text = "x="
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint; textSize = s * 0.42f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
                canvas.drawText(text, r.left + r.width() * 0.08f, r.centerY() + s * 0.14f, tp)
            }
            IconKind.MATRIX -> {
                canvas.drawLine(r.left, r.top, r.left, r.bottom, paint)
                canvas.drawLine(r.right, r.top, r.right, r.bottom, paint)
                for (i in 0..1) for (j in 0..1) {
                    canvas.drawCircle(r.left + r.width() * (0.3f + 0.4f * j), r.top + r.height() * (0.28f + 0.44f * i), s * 0.045f, fillPaint)
                }
            }
            IconKind.FRACTIONS -> {
                canvas.drawLine(r.left + r.width() * 0.05f, r.centerY(), r.right - r.width() * 0.05f, r.centerY(), paint)
                canvas.drawCircle(r.centerX() - r.width() * 0.22f, r.top + r.height() * 0.25f, s * 0.03f, fillPaint)
                canvas.drawCircle(r.centerX() + r.width() * 0.22f, r.bottom - r.height() * 0.25f, s * 0.03f, fillPaint)
            }
            IconKind.CONSTANTS -> {
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint; textSize = s * 0.5f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
                canvas.drawText("π", r.left + r.width() * 0.24f, r.centerY() + s * 0.17f, tp)
            }
            IconKind.GRID -> {
                for (i in 0..2) for (j in 0..2) {
                    canvas.drawCircle(r.left + r.width() * (0.16f + 0.34f * j), r.top + r.height() * (0.16f + 0.34f * i), s * 0.045f, fillPaint)
                }
            }
            IconKind.LIST -> {
                for (i in 0..2) {
                    canvas.drawCircle(r.left + r.width() * 0.12f, r.top + r.height() * (0.2f + 0.3f * i), s * 0.035f, fillPaint)
                    canvas.drawLine(r.left + r.width() * 0.3f, r.top + r.height() * (0.2f + 0.3f * i), r.right, r.top + r.height() * (0.2f + 0.3f * i), paint)
                }
            }
            IconKind.KEYPAD -> {
                for (i in 0..2) for (j in 0..2) {
                    val rr = RectF()
                    rr.left = r.left + j * (r.width() / 3) + s * 0.02f
                    rr.top = r.top + i * (r.height() / 3) + s * 0.02f
                    rr.right = rr.left + r.width() / 3 - s * 0.06f
                    rr.bottom = rr.top + r.height() / 3 - s * 0.06f
                    canvas.drawRoundRect(rr, s * 0.03f, s * 0.03f, paint)
                }
            }
            IconKind.MORE -> {
                for (i in 0..2) canvas.drawCircle(r.centerX(), r.top + r.height() * (0.2f + 0.3f * i), s * 0.035f, fillPaint)
            }
            IconKind.PALETTE -> {
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, paint)
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() * 0.12f, fillPaint)
            }
            IconKind.TEXT -> {
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint; textSize = s * 0.4f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
                canvas.drawText("Aa", r.left + r.width() * 0.06f, r.centerY() + s * 0.14f, tp)
            }
            IconKind.BUG -> {
                canvas.drawCircle(r.centerX(), r.centerY() + r.height() * 0.06f, r.width() * 0.26f, paint)
                canvas.drawLine(r.centerX(), r.top, r.centerX(), r.bottom, paint)
            }
        }
    }
}

/** Convenience: a horizontally laid out row of children with equal weight and gaps. */
class WeightRow(context: Context, private val gapDp: Int = 8) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        val d = resources.displayMetrics.density
        setPadding(0, 0, 0, 0)
        this.gapDp.let { }
    }

    fun addWeighted(view: View) {
        val d = resources.displayMetrics.density
        val params = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        params.marginEnd = (gapDp * d).toInt()
        addView(view, params)
    }
}
