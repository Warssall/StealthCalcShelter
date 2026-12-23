/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Unified settings: appearance (theme/accent/glass/animations/large text), calculator engine
 * (angle unit, precision, notation, exact fractions, implicit multiplication, haptics, sound),
 * security (PIN, biometrics, auto-lock, vault trigger rotation, destructive wipe), about.
 */
package es.arena.stealthcalc.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import es.arena.stealthcalc.calculator.AngleUnit
import es.arena.stealthcalc.calculator.CalculatorSettings
import es.arena.stealthcalc.core.security.AppLockManager
import es.arena.stealthcalc.core.security.DiscreetAccessGate
import es.arena.stealthcalc.core.security.VaultCryptoEngine
import es.arena.stealthcalc.design.AccentPalette
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.ThemeMode
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.theme.ThemePreferences
import es.arena.stealthcalc.ui.widgets.GlassCard
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView

@SuppressLint("ViewConstructor")
class SettingsScreen(
    context: Context,
    private val palette: AppColors,
    private val settings: CalculatorSettings,
    private val themePreferences: ThemePreferences,
    private val lockManager: AppLockManager,
    private val gate: DiscreetAccessGate,
    private val hapticsEnabled: Boolean,
    private val onClose: () -> Unit,
    private val onAnnounce: (String) -> Unit,
    private val onThemeChanged: () -> Unit,
) : android.widget.FrameLayout(context) {

    private val body = LinearLayout(context)

    init {
        setBackgroundColor(palette.background)
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14f), px(12f), px(14f), 0)
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(context).apply {
            text = "Ajustes"
            setTextColor(palette.textPrimary)
            textSize = 24f
            typeface = Type.display()
        })
        titles.addView(TextView(context).apply {
            text = "Todo local · cero telemetría"
            setTextColor(palette.textTertiary)
            textSize = 11f
        })
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val close = android.widget.FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(px(38f), px(38f))
            isClickable = true
            contentDescription = "Cerrar"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
            }
            setOnClickListener { onClose() }
        }
        close.addView(IconView(context, IconKind.CLOSE).apply { tint = palette.textSecondary },
            FrameLayout.LayoutParams(px(16f), px(16f), Gravity.CENTER))
        header.addView(close)
        root.addView(header)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(0, px(10f), 0, px(28f))
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        rebuild()
    }

    private fun rebuild() {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        body.removeAllViews()

        // ---------------------------------------------------------- appearance
        body.addView(sectionLabel("Apariencia"))
        val modeCard = card()
        val modeRow = flowRow()
        ThemeMode.entries.forEach { mode ->
            modeRow.addView(choiceChip(
                label = when (mode) {
                    ThemeMode.SYSTEM -> "Automático"
                    ThemeMode.LIGHT -> "Claro"
                    ThemeMode.DARK -> "Oscuro"
                    ThemeMode.AMOLED -> "AMOLED"
                },
                selected = themePreferences.mode == mode
            ) {
                themePreferences.mode = mode
                onThemeChanged()
                rebuild()
            })
        }
        modeCard.addView(modeRow)
        body.addView(modeCard)

        val accentCard = card()
        val accentRow = flowRow()
        AccentPalette.entries.forEach { accent ->
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent.seed)
                    if (themePreferences.accent == accent) setStroke(px(3f), palette.textPrimary)
                }
                isClickable = true
                contentDescription = accent.label
                setOnClickListener {
                    themePreferences.accent = accent
                    onThemeChanged()
                    rebuild()
                }
            }
            val size = px(34f)
            accentRow.addView(dot, LinearLayout.LayoutParams(size, size).apply {
                marginEnd = px(12f); topMargin = px(4f); bottomMargin = px(4f)
            })
        }
        accentCard.addView(TextView(context).apply {
            text = "Color de acento"
            setTextColor(palette.textSecondary)
            textSize = 12.5f
            setPadding(0, 0, 0, px(8f))
        })
        accentCard.addView(accentRow)
        body.addView(accentCard)

        val effectCard = card()
        effectCard.addView(switchRow("Efectos de cristal", "Superficies translúcidas y bordes suaves", themePreferences.glassEffects) {
            themePreferences.glassEffects = it
            onThemeChanged()
        })
        effectCard.addView(divider())
        effectCard.addView(switchRow("Animaciones", "Transiciones y feedback visual", themePreferences.animations) {
            themePreferences.animations = it
        })
        effectCard.addView(divider())
        effectCard.addView(switchRow("Texto grande", "Aumenta el tamaño para accesibilidad", themePreferences.largeText) {
            themePreferences.largeText = it
            onThemeChanged()
        })
        body.addView(effectCard)

        // ---------------------------------------------------------- calculator
        body.addView(sectionLabel("Calculadora"))
        val calcCard = card()
        calcCard.addView(TextView(context).apply {
            text = "Unidad angular"
            setTextColor(palette.textSecondary)
            textSize = 12.5f
        })
        val angleRow = flowRow()
        listOf(AngleUnit.DEG to "Grados (DEG)", AngleUnit.RAD to "Radianes (RAD)").forEach { (unit, label) ->
            angleRow.addView(choiceChip(label, settings.angleUnit == unit) {
                settings.angleUnit = unit
                onAnnounce("Unidad angular: $label")
                rebuild()
            })
        }
        calcCard.addView(angleRow)
        calcCard.addView(divider())
        calcCard.addView(sliderRow(
            "Precisión decimal",
            "${settings.precision} dígitos",
            settings.precision.coerceIn(2, 30)
        ) { value ->
            settings.precision = value
            onAnnounce("Precisión: $value")
            rebuild()
        })
        calcCard.addView(divider())
        calcCard.addView(switchRow("Notación científica", "Resultados muy grandes o pequeños", settings.scientificNotation) {
            settings.scientificNotation = it
        })
        calcCard.addView(divider())
        calcCard.addView(switchRow("Fracciones exactas", "Muestra resultados racionales cuando son exactos", settings.showExactFractions) {
            settings.showExactFractions = it
        })
        calcCard.addView(divider())
        calcCard.addView(switchRow("Multiplicación implícita", "2(3+4) se interpreta como 2×(3+4)", settings.implicitMultiplication) {
            settings.implicitMultiplication = it
        })
        calcCard.addView(divider())
        calcCard.addView(switchRow("Háptica", "Vibración suave en las teclas", settings.hapticsEnabled) {
            settings.hapticsEnabled = it
        })
        calcCard.addView(divider())
        calcCard.addView(switchRow("Sonido de tecla", "Tono corto del sistema", settings.soundEnabled) {
            settings.soundEnabled = it
        })
        body.addView(calcCard)

        // ---------------------------------------------------------- security
        body.addView(sectionLabel("Seguridad"))
        val secCard = card()
        secCard.addView(infoRow(
            if (lockManager.hasPin) "PIN activo (${lockManager.pinLength()} dígitos)" else "Sin PIN configurado",
            if (lockManager.hasPin) "Protege el acceso a la app entera" else "Recomendado si compartes el dispositivo"
        ))
        secCard.addView(divider())
        secCard.addView(actionRow("Cambiar PIN", if (lockManager.hasPin) "PIN actual + nuevo" else "Configurar un PIN de 4–12 dígitos") {
            showPinDialog()
        })
        if (lockManager.hasPin) {
            secCard.addView(divider())
            secCard.addView(switchRow("Desbloqueo biométrico", availableText(lockManager.canUseBiometrics()), lockManager.biometricEnabled) {
                if (it && !lockManager.canUseBiometrics()) {
                    onAnnounce("Este dispositivo no admite biometría")
                } else {
                    lockManager.biometricEnabled = it
                }
                rebuild()
            })
            secCard.addView(divider())
            val lockRow = flowRow()
            AppLockManager.LockMode.entries.forEach { mode ->
                lockRow.addView(choiceChip(mode.label, lockManager.mode == mode) {
                    lockManager.mode = mode
                    onAnnounce("Bloqueo: ${mode.label}")
                    rebuild()
                })
            }
            secCard.addView(TextView(context).apply {
                text = "Bloquear tras"
                setTextColor(palette.textSecondary)
                textSize = 12.5f
                setPadding(0, px(6f), 0, 0)
            })
            secCard.addView(lockRow)
            secCard.addView(divider())
            secCard.addView(actionRow("Desactivar PIN", "La app dejará de pedir código al abrirse", danger = true) {
                confirm("Desactivar PIN", "¿Seguro? La app quedará sin bloqueo de acceso.") {
                    lockManager.clearPin()
                    onAnnounce("PIN desactivado")
                    rebuild()
                }
            })
        }
        body.addView(secCard)

        body.addView(sectionLabel("Bóveda"))
        val vaultCard = card()
        vaultCard.addView(infoRow(
            if (gate.isVaultProvisioned()) "Bóveda configurada" else "Bóveda no configurada",
            if (gate.isVaultProvisioned()) "Se abre con tu secuencia secreta" else "Pulsa 0.0000 = en la calculadora para configurarla"
        ))
        if (gate.isVaultProvisioned()) {
            vaultCard.addView(divider())
            vaultCard.addView(actionRow("Cambiar secuencia secreta", "Debe estar desbloqueada la bóveda") {
                showRotateSequenceDialog()
            })
            vaultCard.addView(divider())
            vaultCard.addView(actionRow("Destruir bóveda", "Borrado criptográfico irreversible", danger = true) {
                confirm("Destruir bóveda", "Se borrarán notas, archivos e instancias de forma irreversible.") {
                    try {
                        gate.destroyVaultCompletely()
                        onAnnounce("Bóveda destruida")
                        rebuild()
                    } catch (e: Exception) {
                        onAnnounce("Error: ${e.message}")
                    }
                }
            })
        }
        body.addView(vaultCard)

        // ---------------------------------------------------------- about
        body.addView(sectionLabel("Acerca de"))
        val aboutCard = card()
        aboutCard.addView(infoRow("StealthCalcShelter 1.0.0", "Calculadora exacta + bóveda cifrada + Shelter"))
        aboutCard.addView(divider())
        aboutCard.addView(infoRow("Motor", "AOSP ExactCalculator · aritmética CR de precisión arbitraria"))
        aboutCard.addView(divider())
        aboutCard.addView(infoRow("Privacidad", "Sin red, sin anuncios, sin analítica. Los datos nunca salen del dispositivo."))
        aboutCard.addView(divider())
        aboutCard.addView(infoRow("Licencia", "Apache-2.0 · integración Shelter mediante intents públicos (GPL-3.0, sin enlace)"))
        body.addView(aboutCard)

        body.addView(TextView(context).apply {
            text = "Compilado ${BuildInfo.buildDate} · ${BuildInfo.gitHash}"
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(0, px(16f), 0, 0)
        })
    }

    private object BuildInfo {
        val buildDate: String = "2026-12-04"
        val gitHash: String = "dev"
    }

    // ------------------------------------------------------------- dialogs

    private fun showPinDialog() {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20f), px(8f), px(20f), 0)
        }
        fun pinField(hint: String): EditText = EditText(context).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(withAlpha(palette.textPrimary, 0.05f))
            }
            setPadding(px(10f), px(8f), px(10f), px(8f))
        }
        val currentField = if (lockManager.hasPin) pinField("PIN actual") else null
        val newField = pinField("Nuevo PIN (4–12 dígitos)")
        val repeatField = pinField("Repite el nuevo PIN")
        if (currentField != null) column.addView(currentField, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(6f) })
        column.addView(newField, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(6f) })
        column.addView(repeatField, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        android.app.AlertDialog.Builder(context)
            .setTitle(if (lockManager.hasPin) "Cambiar PIN" else "Configurar PIN")
            .setView(column)
            .setPositiveButton("Guardar") { _, _ ->
                val current = currentField?.text?.toString().orEmpty()
                val newPin = newField.text.toString()
                val repeat = repeatField.text.toString()
                when {
                    currentField != null && !lockManager.verifyPin(current.toCharArray()) ->
                        onAnnounce("PIN actual incorrecto")
                    newPin != repeat -> onAnnounce("Los PIN no coinciden")
                    newPin.length !in 4..12 -> onAnnounce("El PIN debe tener 4–12 dígitos")
                    else -> try {
                        lockManager.setPin(newPin.toCharArray())
                        onAnnounce("PIN actualizado")
                        rebuild()
                    } catch (e: Exception) {
                        onAnnounce(e.message ?: "Error")
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showRotateSequenceDialog() {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val field = EditText(context).apply {
            hint = "Nueva secuencia (mín. 6, ej. 1234.5678)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            setPadding(px(16f), px(10f), px(16f), px(10f))
        }
        android.app.AlertDialog.Builder(context)
            .setTitle("Cambiar secuencia secreta")
            .setMessage("Se introduce en la calculadora como una operación normal, seguida de «=».")
            .setView(field)
            .setPositiveButton("Cambiar") { _, _ ->
                try {
                    gate.rotateCode(field.text.toString())
                    onAnnounce("Secuencia actualizada")
                } catch (e: Exception) {
                    onAnnounce(e.message ?: "Error")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirm(title: String, message: String, action: () -> Unit) {
        android.app.AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Continuar") { _, _ -> action() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ------------------------------------------------------------- primitives

    private fun sectionLabel(text: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text.uppercase()
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            letterSpacing = 0.12f
            typeface = Type.title()
            setPadding((4 * d).toInt(), (16 * d).toInt(), 0, (6 * d).toInt())
        }
    }

    private fun card(): GlassCard {
        val d = resources.displayMetrics.density
        val card = GlassCard(context, radiusDp = 18f).apply {
            setCardColors(palette)
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        }
        card.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (8 * d).toInt()
        }
        return card
    }

    private fun flowRow(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, (4 * resources.displayMetrics.density).toInt(), 0, (4 * resources.displayMetrics.density).toInt())
    }

    private fun divider(): View {
        val d = resources.displayMetrics.density
        return View(context).apply {
            setBackgroundColor(withAlpha(palette.textPrimary, if (palette.dark) 0.07f else 0.05f))
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = (8 * d).toInt(); bottomMargin = (8 * d).toInt()
            }
        }
    }

    private fun choiceChip(label: String, selected: Boolean, action: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            text = label
            textSize = 12.5f
            typeface = if (selected) Type.title() else Type.body()
            setTextColor(if (selected) palette.accent else palette.textSecondary)
            background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(if (selected) withAlpha(palette.accent, 0.16f) else withAlpha(palette.textPrimary, 0.04f))
                if (selected) setStroke((1.2f * d).toInt().coerceAtLeast(1), withAlpha(palette.accent, 0.45f))
            }
            setPadding((12 * d).toInt(), (7 * d).toInt(), (12 * d).toInt(), (7 * d).toInt())
            isClickable = true
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6 * d).toInt() }
        }
    }

    private fun switchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val d = resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = title
            setTextColor(palette.textPrimary)
            textSize = 14f
            typeface = Type.body()
        })
        texts.addView(TextView(context).apply {
            text = subtitle
            setTextColor(palette.textTertiary)
            textSize = 10.5f
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val toggle = Switch(context).apply {
            isChecked = checked
            thumbTintList = android.content.res.ColorStateList.valueOf(if (checked) palette.accent else palette.textTertiary)
            trackTintList = android.content.res.ColorStateList.valueOf(withAlpha(palette.accent, if (checked) 0.45f else 0.15f))
            setOnCheckedChangeListener { _, value ->
                thumbTintList = android.content.res.ColorStateList.valueOf(if (value) palette.accent else palette.textTertiary)
                trackTintList = android.content.res.ColorStateList.valueOf(withAlpha(palette.accent, if (value) 0.45f else 0.15f))
                onChange(value)
                Haptics.soft(this, hapticsEnabled)
            }
        }
        row.addView(toggle)
        return row
    }

    private fun infoRow(title: String, subtitle: String): View {
        val d = resources.displayMetrics.density
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
        }
        column.addView(TextView(context).apply {
            text = title
            setTextColor(palette.textPrimary)
            textSize = 13.5f
            typeface = Type.title()
        })
        column.addView(TextView(context).apply {
            text = subtitle
            setTextColor(palette.textTertiary)
            textSize = 11f
        })
        return column
    }

    private fun actionRow(title: String, subtitle: String, danger: Boolean = false, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
            isClickable = true
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = title
            setTextColor(if (danger) palette.danger else palette.textPrimary)
            textSize = 13.5f
            typeface = Type.title()
        })
        texts.addView(TextView(context).apply {
            text = subtitle
            setTextColor(palette.textTertiary)
            textSize = 10.5f
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(IconView(context, IconKind.BACK).apply {
            tint = if (danger) palette.danger else palette.textTertiary
            rotation = 180f
        }, LinearLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt()))
        return row
    }

    private fun sliderRow(title: String, value: String, current: Int, onChange: (Int) -> Unit): View {
        val d = resources.displayMetrics.density
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(context).apply {
            text = title
            setTextColor(palette.textPrimary)
            textSize = 13.5f
            typeface = Type.body()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(context).apply {
            text = value
            setTextColor(palette.accent)
            textSize = 12f
            typeface = Type.mono()
        })
        column.addView(head)
        val seek = android.widget.SeekBar(context).apply {
            max = 28
            progress = (current - 2).coerceIn(0, 28)
            progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                    onChange(2 + (sb?.progress ?: 13))
                    Haptics.soft(this@SettingsScreen, hapticsEnabled)
                }
            })
        }
        column.addView(seek)
        return column
    }

    private fun availableText(available: Boolean): String =
        if (available) "Huella / rostro disponible" else "No disponible en este dispositivo"
}
