/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Design system
 * =============
 * The whole application is drawn with the Android framework (no third-party UI runtime), which
 * keeps the APK small, the startup fast and every screen verifiable in this build environment.
 *
 * This file defines the single source of truth for:
 *   * color palettes (light / dark / AMOLED) generated from one accent seed,
 *   * glass surfaces (subtle translucency + hairline border + soft shadow),
 *   * typography scale (system fonts only),
 *   * spacing, corner radii and motion durations,
 *   * haptic vocabulary.
 */
package es.arena.stealthcalc.design

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.HapticFeedbackConstants
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable

enum class AccentPalette(val id: String, val label: String, val seed: Int) {
    VIOLET("violet", "Violeta", 0xFF7C5CFF.toInt()),
    INDIGO("indigo", "Índigo", 0xFF4F62FF.toInt()),
    CYAN("cyan", "Cian", 0xFF00A5C8.toInt()),
    TEAL("teal", "Verde azulado", 0xFF0F9E8D.toInt()),
    ROSE("rose", "Rosa", 0xFFE0467C.toInt()),
    AMBER("amber", "Ámbar", 0xFFC98A00.toInt()),
    EMERALD("emerald", "Esmeralda", 0xFF10964A.toInt()),
    GRAPHITE("graphite", "Grafito", 0xFF6F7889.toInt());

    companion object {
        fun from(id: String?): AccentPalette = entries.firstOrNull { it.id == id } ?: VIOLET
    }
}

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "Automático"),
    LIGHT("light", "Claro"),
    DARK("dark", "Oscuro"),
    AMOLED("amoled", "AMOLED");

    companion object {
        fun from(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/**
 * Fully resolved color set for one (mode, accent) combination. Everything the UI draws comes from
 * here, which guarantees contrast consistency across screens.
 */
class AppColors(
    val dark: Boolean,
    val amoled: Boolean,
    val accent: Int,
    val accentStrong: Int,
    val onAccent: Int,
    val background: Int,
    val backgroundElevated: Int,
    val surface: Int,
    val surfaceAlt: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textTertiary: Int,
    val outline: Int,
    val glassTop: Int,
    val glassBottom: Int,
    val glassBorder: Int,
    val keySurface: Int,
    val keySurfacePressed: Int,
    val operatorSurface: Int,
    val displaySurface: Int,
    val success: Int,
    val warning: Int,
    val danger: Int,
    val chartPalette: IntArray
) {
    fun accentAlpha(alpha: Float): Int = withAlpha(accent, alpha)

    companion object {
        fun resolve(mode: ThemeMode, palette: AccentPalette, systemIsDark: Boolean): AppColors {
            val dark = when (mode) {
                ThemeMode.SYSTEM -> systemIsDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.AMOLED -> true
            }
            val amoled = mode == ThemeMode.AMOLED
            val seed = palette.seed
            return if (dark) {
                val accent = lighten(seed, 0.20f)
                AppColors(
                    dark = true,
                    amoled = amoled,
                    accent = accent,
                    accentStrong = lighten(seed, 0.34f),
                    onAccent = if (perceivedLuminance(accent) > 0.55f) 0xFF101018.toInt() else Color.WHITE,
                    background = if (amoled) Color.BLACK else 0xFF0D0E13.toInt(),
                    backgroundElevated = if (amoled) 0xFF070708.toInt() else 0xFF111219.toInt(),
                    surface = if (amoled) 0xFF0A0A0C.toInt() else 0xFF161821.toInt(),
                    surfaceAlt = if (amoled) 0xFF121216.toInt() else 0xFF1E212C.toInt(),
                    textPrimary = 0xFFF0F1F7.toInt(),
                    textSecondary = 0xFFB4B8C8.toInt(),
                    textTertiary = 0xFF858B9E.toInt(),
                    outline = if (amoled) 0xFF23242B.toInt() else 0xFF33374A.toInt(),
                    glassTop = withAlpha(0xFFFFFFFF.toInt(), if (amoled) 0.055f else 0.075f),
                    glassBottom = withAlpha(0xFF000000.toInt(), if (amoled) 0.18f else 0.24f),
                    glassBorder = withAlpha(0xFFFFFFFF.toInt(), if (amoled) 0.07f else 0.10f),
                    keySurface = if (amoled) 0xFF131317.toInt() else 0xFF1B1E28.toInt(),
                    keySurfacePressed = if (amoled) 0xFF232329.toInt() else 0xFF2A2E3C.toInt(),
                    operatorSurface = withAlpha(accent, 0.16f),
                    displaySurface = if (amoled) 0xFF08080A.toInt() else 0xFF14161E.toInt(),
                    success = 0xFF5BD9A6.toInt(),
                    warning = 0xFFF2C45C.toInt(),
                    danger = 0xFFFF7B72.toInt(),
                    chartPalette = intArrayOf(
                        accent, 0xFF5BD9A6.toInt(), 0xFFF2C45C.toInt(), 0xFF6FA8FF.toInt(), 0xFFF08AC2.toInt()
                    )
                )
            } else {
                AppColors(
                    dark = false,
                    amoled = false,
                    accent = seed,
                    accentStrong = darken(seed, 0.18f),
                    onAccent = Color.WHITE,
                    background = 0xFFF4F5FA.toInt(),
                    backgroundElevated = 0xFFEDEFF7.toInt(),
                    surface = Color.WHITE,
                    surfaceAlt = 0xFFF7F8FC.toInt(),
                    textPrimary = 0xFF15161D.toInt(),
                    textSecondary = 0xFF4E5262.toInt(),
                    textTertiary = 0xFF7C8194.toInt(),
                    outline = 0xFFD9DCE7.toInt(),
                    glassTop = withAlpha(Color.WHITE, 0.85f),
                    glassBottom = withAlpha(0xFFF3F4FA.toInt(), 0.92f),
                    glassBorder = withAlpha(0xFF15161D.toInt(), 0.07f),
                    keySurface = Color.WHITE,
                    keySurfacePressed = 0xFFE9EBF4.toInt(),
                    operatorSurface = withAlpha(seed, 0.10f),
                    displaySurface = Color.WHITE,
                    success = 0xFF0F7D57.toInt(),
                    warning = 0xFF8A5F00.toInt(),
                    danger = 0xFFB3261E.toInt(),
                    chartPalette = intArrayOf(
                        seed, 0xFF0F7D57.toInt(), 0xFFB3261E.toInt(), 0xFF2E5FC0.toInt(), 0xFF8A3FC0.toInt()
                    )
                )
            }
        }
    }
}

fun withAlpha(color: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
    return (color and 0x00FFFFFF) or (a shl 24)
}

fun mix(a: Int, b: Int, t: Float): Int {
    val tt = t.coerceIn(0f, 1f)
    return Color.argb(
        (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * tt).toInt(),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * tt).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * tt).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * tt).toInt()
    )
}

fun lighten(color: Int, amount: Float): Int = mix(color, Color.WHITE, amount)

fun darken(color: Int, amount: Float): Int = mix(color, Color.BLACK, amount)

fun perceivedLuminance(color: Int): Float {
    fun channel(c: Int): Float {
        val s = c / 255f
        return if (s <= 0.03928f) s / 12.92f else Math.pow(((s + 0.055) / 1.055).toDouble(), 2.4).toFloat()
    }
    return 0.2126f * channel(Color.red(color)) + 0.7152f * channel(Color.green(color)) + 0.0722f * channel(Color.blue(color))
}

/** Contrast ratio per WCAG 2.1, used by the accessibility self-check screen. */
fun contrastRatio(foreground: Int, background: Int): Float {
    val l1 = perceivedLuminance(foreground) + 0.05f
    val l2 = perceivedLuminance(background) + 0.05f
    return if (l1 > l2) l1 / l2 else l2 / l1
}

/** Spacing scale (dp). */
object Space {
    const val XS = 4
    const val S = 8
    const val M = 12
    const val L = 16
    const val XL = 22
    const val XXL = 28
    const val SCREEN = 18
}

/** Corner radii (dp). */
object Radii {
    const val S = 12
    const val M = 18
    const val L = 24
    const val XL = 30
    const val PILL = 999
}

/** Motion timings (ms). */
object Motion {
    const val FAST = 140
    const val MEDIUM = 240
    const val SLOW = 420
    const val LONG = 720
}

/** Haptic vocabulary, honouring the user preference. */
object Haptics {
    fun soft(view: View, enabled: Boolean) {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun confirm(view: View, enabled: Boolean) {
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun reject(view: View, enabled: Boolean) {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

/** Typography helpers: system font family only (guaranteed present on every device). */
object Type {
    fun display(): Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

    fun headline(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fun title(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fun body(): Typeface = Typeface.SANS_SERIF
    fun mono(): Typeface = Typeface.create("monospace", Typeface.NORMAL)

    fun sp(view: View, sp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, sp, view.resources.displayMetrics
    )
}

/** Drawable factory used across the app: glass cards, keys, pills and chips. */
object Surfaces {

    fun rounded(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeWidthDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dpToPx(radiusDp).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dpToPx(strokeWidthDp), strokeColor)
        }

    fun verticalGradient(top: Int, bottom: Int, radiusDp: Float, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
            cornerRadius = dpToPx(radiusDp).toFloat()
            if (strokeColor != null) setStroke(dpToPx(1f), strokeColor)
        }

    /** Ripple-enabled (API 21+) drawable with the given ripple color. */
    fun ripple(mask: Drawable, rippleColor: Int): Drawable {
        val colors = ColorStateList.valueOf(rippleColor)
        return RippleDrawable(colors, mask, null)
    }

    /** Glass card: gradient body + hairline border + optional soft shadow (elevation on the view). */
    fun glassCard(colors: AppColors, radiusDp: Float = Radii.L.toFloat(), elevated: Boolean = false): Drawable {
        val top = if (elevated) colors.surfaceAlt else colors.glassTop
        val bottom = if (elevated) colors.surface else colors.glassBottom
        val layers = arrayOf<Drawable>(
            rounded(top, radiusDp, colors.glassBorder),
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
                cornerRadius = dpToPx(radiusDp).toFloat()
                setStroke(dpToPx(1f), colors.glassBorder)
            }
        )
        return LayerDrawable(layers)
    }

    fun dpToPx(dp: Float, density: Float = 2.75f): Int = (dp * density).toInt()

    fun dpToPx(context: Context, dp: Float): Int =
        (dp * context.resources.displayMetrics.density + 0.5f).toInt()
}
