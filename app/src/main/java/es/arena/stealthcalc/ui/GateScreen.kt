/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * First-run vault setup and secret rotation.  Mirrors the behaviour of the previous version:
 * the user must press 0.0000 = to reach this screen, then chooses a secret sequence that must
 * contain at least four digits (six to thirty-two characters).  Nothing about the vault is
 * provisioned until the sequence is confirmed and written atomically.
 */
package es.arena.stealthcalc.ui.security

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import es.arena.stealthcalc.core.security.DiscreetAccessGate
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView

@SuppressLint("ViewConstructor")
class GateScreen(
    context: Context,
    private val palette: AppColors,
    private val gate: DiscreetAccessGate,
    private val hapticsEnabled: Boolean,
    private val onProvisioned: () -> Unit,
    private val onClose: () -> Unit,
    private val onAnnounce: (String) -> Unit,
) : FrameLayout(context) {

    private lateinit var errorView: TextView
    private lateinit var sequenceField: EditText
    private lateinit var confirmField: EditText

    init {
        setBackgroundColor(palette.background)
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val scroll = android.widget.ScrollView(context).apply { isFillViewport = true }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(26f), px(20f), px(26f), px(24f))
        }
        scroll.addView(column)
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        column.addView(IconView(context, IconKind.SHIELD).apply { tint = palette.accent },
            LinearLayout.LayoutParams(px(38f), px(38f)).apply { topMargin = px(10f) })
        column.addView(TextView(context).apply {
            text = "Configurar bóveda privada"
            setTextColor(palette.textPrimary)
            textSize = 23f
            typeface = Type.display()
            setPadding(0, px(12f), 0, px(4f))
        })
        column.addView(TextView(context).apply {
            text = "Has activado la puerta discreta. Elige una secuencia secreta: se introducirá en la " +
                "calculadora como una operación normal (por ejemplo 12345678) y seguida de «=» abrirá " +
                "esta bóveda. Entre 6 y 32 caracteres, con al menos 6 dígitos."
            setTextColor(palette.textTertiary)
            textSize = 12.5f
            setLineSpacing(px(3f).toFloat(), 1f)
        })

        column.addView(fieldLabel("Secuencia secreta"))
        val seq = pinLikeInput("Mínimo 6 caracteres")
        sequenceField = seq
        column.addView(seq)

        column.addView(fieldLabel("Repite la secuencia"))
        val conf = pinLikeInput("Repite para confirmar")
        confirmField = conf
        column.addView(conf)

        val errors = TextView(context).apply {
            setTextColor(palette.danger)
            textSize = 12f
            setPadding(0, px(8f), 0, 0)
            minHeight = px(18f)
        }
        errorView = errors
        column.addView(errors)

        val primary = TextView(context).apply {
            text = "Crear bóveda cifrada"
            gravity = Gravity.CENTER
            setTextColor(palette.onAccent)
            textSize = 15f
            typeface = Type.title()
            background = GradientDrawable().apply {
                cornerRadius = 16 * d
                setColor(palette.accent)
            }
            isClickable = true
            setOnClickListener { provision() }
        }
        column.addView(primary, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(50f)).apply {
            topMargin = px(6f)
        })

        val cancel = TextView(context).apply {
            text = "Volver a la calculadora"
            gravity = Gravity.CENTER
            setTextColor(palette.textSecondary)
            textSize = 13f
            typeface = Type.body()
            isClickable = true
            setOnClickListener { onClose() }
        }
        column.addView(cancel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(44f)).apply {
            topMargin = px(6f)
        })

        column.addView(TextView(context).apply {
            text = "La secuencia nunca se guarda en claro: se usa para derivar una clave PBKDF2 que " +
                "cifra la clave maestra, protegida además por el AndroidKeyStore. Si la olvidas, los " +
                "datos serán irrecuperables."
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            setLineSpacing(px(2f).toFloat(), 1f)
            setPadding(0, px(14f), 0, 0)
        })
    }

    private fun fieldLabel(text: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(palette.textSecondary)
            textSize = 12f
            typeface = Type.title()
            setPadding(0, (14 * d).toInt(), 0, (5 * d).toInt())
        }
    }

    private fun pinLikeInput(hint: String): EditText {
        val d = resources.displayMetrics.density
        return EditText(context).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            textSize = 17f
            typeface = Type.mono()
            background = GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.07f else 0.05f))
                setStroke((1 * d).toInt().coerceAtLeast(1), palette.glassBorder)
            }
            setPadding((12 * d).toInt(), (11 * d).toInt(), (12 * d).toInt(), (11 * d).toInt())
        }
    }

    private fun provision() {
        val first = sequenceField.text.toString()
        val second = confirmField.text.toString()
        when {
            first.isEmpty() -> error("Introduce una secuencia")
            first != second -> error("Las secuencias no coinciden")
            !DiscreetAccessGate.isValidUserSequenceFormat(
                DiscreetAccessGate.normalizeSequence(first) ?: ""
            ) -> error("Secuencia no válida: mínimo 6 caracteres y 6 dígitos")
            else -> {
                try {
                    gate.provisionInitialCode(first)
                    Haptics.confirm(this, hapticsEnabled)
                    onAnnounce("Bóveda creada")
                    onProvisioned()
                } catch (e: Exception) {
                    error(e.message ?: "No se pudo crear la bóveda")
                    Haptics.reject(this, hapticsEnabled)
                }
            }
        }
    }

    private fun error(message: String) {
        errorView.text = message
    }
}
