package org.refugio.messenger.ui

import android.content.Context
import android.provider.Settings
import org.refugio.messenger.R

/**
 * Gestor de temas visuales (solo capa de presentación).
 * AMOLED Violet (predeterminado), Midnight Purple y Deep Space.
 * La preferencia `ui_theme` se guarda en `refugio.settings` (clave nueva;
 * no altera datos, protocolos ni mecanismos de seguridad existentes).
 */
object ThemeManager {
    const val PREFS = "refugio.settings"
    const val KEY = "ui_theme"
    const val AMOLED = "amoled"
    const val MIDNIGHT = "midnight"
    const val DEEPSPACE = "deepspace"

    fun current(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, AMOLED) ?: AMOLED

    /** Debe llamarse antes de `super.onCreate` en cada Activity. */
    fun apply(ctx: Context) {
        when (current(ctx)) {
            MIDNIGHT -> ctx.setTheme(R.style.Theme_Allwars_Midnight)
            DEEPSPACE -> ctx.setTheme(R.style.Theme_Allwars_DeepSpace)
            else -> ctx.setTheme(R.style.Theme_Allwars_Amoled)
        }
    }

    fun set(ctx: Context, value: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, value).apply()
    }

    /** Respeta la preferencia del sistema de reducción de movimiento (escala de animadores 0). */
    fun reduceMotion(ctx: Context): Boolean =
        try {
            Settings.Global.getFloat(
                ctx.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f
        } catch (e: Exception) {
            false
        }
}
