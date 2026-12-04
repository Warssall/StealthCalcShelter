/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Visual configuration store: theme mode, accent palette, glass intensity, haptics, font scale…
 * Everything is kept in one place so both activities and the design system can read the same
 * values; changes are applied live (no restart) through an in-process observer list.
 */
package es.arena.stealthcalc.ui.theme

import android.content.Context
import android.content.SharedPreferences
import es.arena.stealthcalc.design.AccentPalette
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.ThemeMode

class ThemePreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("theme_preferences", Context.MODE_PRIVATE)

    var mode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString(KEY_MODE, ThemeMode.SYSTEM.name)!!) }
            .getOrDefault(ThemeMode.SYSTEM)
        set(value) { prefs.edit().putString(KEY_MODE, value.name).apply(); notifyChanged() }

    var accent: AccentPalette
        get() = runCatching { AccentPalette.valueOf(prefs.getString(KEY_ACCENT, AccentPalette.VIOLET.name)!!) }
            .getOrDefault(AccentPalette.VIOLET)
        set(value) { prefs.edit().putString(KEY_ACCENT, value.name).apply(); notifyChanged() }

    var glassEffects: Boolean
        get() = prefs.getBoolean(KEY_GLASS, true)
        set(value) { prefs.edit().putBoolean(KEY_GLASS, value).apply(); notifyChanged() }

    var animations: Boolean
        get() = prefs.getBoolean(KEY_ANIM, true)
        set(value) { prefs.edit().putBoolean(KEY_ANIM, value).apply(); notifyChanged() }

    var largeText: Boolean
        get() = prefs.getBoolean(KEY_LARGE_TEXT, false)
        set(value) { prefs.edit().putBoolean(KEY_LARGE_TEXT, value).apply(); notifyChanged() }

    var lastTab: Int
        get() = prefs.getInt(KEY_LAST_TAB, 0)
        set(value) { prefs.edit().putInt(KEY_LAST_TAB, value).apply() }

    fun resolveColors(systemIsDark: Boolean): AppColors = AppColors.resolve(mode, accent, systemIsDark)

    private fun notifyChanged() {
        listeners.forEach { it() }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private val listeners = ArrayList<() -> Unit>()

    companion object {
        private const val KEY_MODE = "mode"
        private const val KEY_ACCENT = "accent"
        private const val KEY_GLASS = "glass"
        private const val KEY_ANIM = "animations"
        private const val KEY_LARGE_TEXT = "large_text"
        private const val KEY_LAST_TAB = "last_tab"
    }
}
