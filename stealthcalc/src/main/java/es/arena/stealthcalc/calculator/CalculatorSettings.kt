/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Calculator preferences: angle unit, precision, memory register, scientific notation, haptics and
 * the encrypted vault trigger configuration (shared with the security layer).
 *
 * The memory register is persisted with OFFSET=1 like the original AOSP Evaluator (index 0 means
 * "empty"), so a memory recalled by the previous version is still available.
 */
package es.arena.stealthcalc.calculator

import android.content.Context
import android.content.SharedPreferences

class CalculatorSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    var angleUnit: AngleUnit
        get() = runCatching { AngleUnit.valueOf(prefs.getString(KEY_ANGLE, AngleUnit.RAD.name)!!) }
            .getOrDefault(AngleUnit.RAD)
        set(value) = prefs.edit().putString(KEY_ANGLE, value.name).apply()

    /** Number of significant/fractional digits used when rendering approximate results (2..30). */
    var precision: Int
        get() = prefs.getInt(KEY_PRECISION, 15).coerceIn(2, 30)
        set(value) = prefs.edit().putInt(KEY_PRECISION, value.coerceIn(2, 30)).apply()

    var scientificNotation: Boolean
        get() = prefs.getBoolean(KEY_SCI_NOTATION, false)
        set(value) = prefs.edit().putBoolean(KEY_SCI_NOTATION, value).apply()

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTICS, value).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUND, false)
        set(value) = prefs.edit().putBoolean(KEY_SOUND, value).apply()

    var thousandSeparators: Boolean
        get() = prefs.getBoolean(KEY_SEPARATORS, true)
        set(value) = prefs.edit().putBoolean(KEY_SEPARATORS, value).apply()

    var showExactFractions: Boolean
        get() = prefs.getBoolean(KEY_EXACT, true)
        set(value) = prefs.edit().putBoolean(KEY_EXACT, value).apply()

    var implicitMultiplication: Boolean
        get() = prefs.getBoolean(KEY_IMPLICIT_MULT, true)
        set(value) = prefs.edit().putBoolean(KEY_IMPLICIT_MULT, value).apply()

    var lastExpression: String
        get() = prefs.getString(KEY_LAST_EXPRESSION, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_EXPRESSION, value.take(4096)).apply()

    var lastResult: String
        get() = prefs.getString(KEY_LAST_RESULT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_RESULT, value.take(4096)).apply()

    /** Memory register; null when empty. Persisted as a decimal string plus an explicit flag. */
    var memory: CalcValue?
        get() {
            if (!prefs.getBoolean(KEY_MEMORY_SET, false)) return null
            val raw = prefs.getString(KEY_MEMORY_VALUE, null) ?: return null
            return CalcValueCodec.decode(raw)
        }
        set(value) {
            val editor = prefs.edit()
            if (value == null) {
                editor.remove(KEY_MEMORY_VALUE).putBoolean(KEY_MEMORY_SET, false)
            } else {
                editor.putString(KEY_MEMORY_VALUE, CalcValueCodec.encode(value)).putBoolean(KEY_MEMORY_SET, true)
            }
            editor.apply()
        }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREF_NAME = "calculator_preferences"
        private const val KEY_ANGLE = "angle_unit"
        private const val KEY_PRECISION = "precision"
        private const val KEY_SCI_NOTATION = "scientific_notation"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_SOUND = "sound"
        private const val KEY_SEPARATORS = "thousand_separators"
        private const val KEY_EXACT = "exact_fractions"
        private const val KEY_IMPLICIT_MULT = "implicit_multiplication"
        private const val KEY_LAST_EXPRESSION = "last_expression"
        private const val KEY_LAST_RESULT = "last_result"
        private const val KEY_MEMORY_SET = "memory_set"
        private const val KEY_MEMORY_VALUE = "memory_value"
    }
}

/**
 * Bounded-memory text codec for calculator values (used by the memory register and by the
 * assistant "save to variable" flows). Always reversible and exact for real values.
 */
object CalcValueCodec {
    fun encode(value: CalcValue): String = when (value) {
        is CalcValue.Real -> "R:" + value.decimal.toPlainString()
        is CalcValue.Approx -> "A:" + value.number
        is CalcValue.Cplx -> "C:${value.number.re}:${value.number.im}"
    }

    fun decode(raw: String): CalcValue? = try {
        when {
            raw.startsWith("R:") -> CalcValue.Real(java.math.BigDecimal(raw.substring(2)))
            raw.startsWith("A:") -> CalcValue.Approx(raw.substring(2).toDouble())
            raw.startsWith("C:") -> {
                val parts = raw.substring(2).split(':')
                CalcValue.Cplx(Complex(parts[0].toDouble(), parts[1].toDouble()))
            }
            else -> CalcValue.Real(java.math.BigDecimal(raw))
        }
    } catch (_: Exception) {
        null
    }
}
