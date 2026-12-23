/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * App lock screen.  Draws a numeric PIN pad, shows lockout cooldowns and offers a biometric
 * prompt when the device supports it.  Verification never happens in this class: it delegates
 * to [AppLockManager] so the same throttling applies everywhere.
 */
package es.arena.stealthcalc.ui.security

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import es.arena.stealthcalc.core.security.AppLockManager
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView

@SuppressLint("ViewConstructor")
class LockScreen(
    context: Context,
    private val palette: AppColors,
    private val lockManager: AppLockManager,
    private val hapticsEnabled: Boolean,
    private val onUnlocked: () -> Unit,
    private val onBiometricRequested: () -> Unit,
) : FrameLayout(context) {

    private val dotsRow = LinearLayout(context)
    private val messageView = TextView(context)
    private var entered = StringBuilder()

    /** Digits to ask for: the configured PIN length, or a generic 12-pad when unknown. */
    private var maxLength = lockManager.pinLength().takeIf { it in 4..12 } ?: 12

    init {
        setBackgroundColor(palette.background)
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(28f), 0, px(28f), px(28f))
        }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        column.addView(View(context), LinearLayout.LayoutParams(1, 0, 0.6f))
        column.addView(IconView(context, IconKind.LOCK).apply { tint = palette.accent },
            LinearLayout.LayoutParams(px(34f), px(34f)))
        column.addView(TextView(context).apply {
            text = "App bloqueada"
            setTextColor(palette.textPrimary)
            textSize = 22f
            typeface = Type.display()
            gravity = Gravity.CENTER
            setPadding(0, px(12f), 0, px(4f))
        })
        column.addView(TextView(context).apply {
            text = "Introduce tu PIN para continuar"
            setTextColor(palette.textTertiary)
            textSize = 12.5f
            gravity = Gravity.CENTER
        })

        dotsRow.orientation = LinearLayout.HORIZONTAL
        dotsRow.gravity = Gravity.CENTER
        column.addView(dotsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(40f)).apply {
            topMargin = px(18f)
        })

        messageView.apply {
            setTextColor(palette.danger)
            textSize = 12f
            gravity = Gravity.CENTER
            minHeight = px(18f)
        }
        column.addView(messageView)

        val pad = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val keys = listOf(
            listOf("1", "2", "3"), listOf("4", "5", "6"),
            listOf("7", "8", "9"), listOf("bio", "0", "del")
        )
        for (rowKeys in keys) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (key in rowKeys) {
                row.addView(pinKey(key), LinearLayout.LayoutParams(0, px(58f), 1f).apply {
                    marginStart = px(6f); marginEnd = px(6f); topMargin = px(4f); bottomMargin = px(4f)
                })
            }
            pad.addView(row)
        }
        column.addView(pad, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(14f)
        })
        column.addView(TextView(context).apply {
            text = "Bloqueo automático activo · ${lockManager.mode.label}"
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(0, px(14f), 0, 0)
        })
        column.addView(View(context), LinearLayout.LayoutParams(1, 0, 0.4f))

        renderDots()
        if (lockManager.biometricEnabled) {
            post { onBiometricRequested() }
        }
    }

    private fun renderDots() {
        val d = resources.displayMetrics.density
        dotsRow.removeAllViews()
        for (i in 0 until maxLength) {
            val dot = View(context)
            val filled = i < entered.length
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (filled) palette.accent else withAlpha(palette.textPrimary, 0.18f))
            }
            val sizeDp = if (filled) 11f else 8f
            val size = (sizeDp * d).toInt()
            dotsRow.addView(dot, LinearLayout.LayoutParams(size, size).apply {
                marginStart = (4 * d).toInt(); marginEnd = (4 * d).toInt()
            })
        }
    }

    private fun pinKey(key: String): View {
        val d = resources.displayMetrics.density
        val isSpecial = key == "bio" || key == "del"
        val container = FrameLayout(context).apply {
            isClickable = true
            if (key == "bio") {
                visibility = if (lockManager.canUseBiometrics()) View.VISIBLE else View.INVISIBLE
            }
            background = GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(if (isSpecial) android.graphics.Color.TRANSPARENT else withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
            }
            setOnClickListener { onKey(key) }
        }
        when (key) {
            "bio" -> container.addView(IconView(context, IconKind.SHIELD_CHECK).apply { tint = palette.accent },
                LayoutParams((22 * d).toInt(), (22 * d).toInt(), Gravity.CENTER))
            "del" -> container.addView(IconView(context, IconKind.BACK).apply { tint = palette.textSecondary },
                LayoutParams((20 * d).toInt(), (20 * d).toInt(), Gravity.CENTER))
            else -> container.addView(TextView(context).apply {
                text = key
                setTextColor(palette.textPrimary)
                textSize = 24f
                typeface = Type.title()
                gravity = Gravity.CENTER
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        return container
    }

    private fun onKey(key: String) {
        when (key) {
            "del" -> if (entered.isNotEmpty()) {
                entered.deleteCharAt(entered.length - 1)
                renderDots()
                Haptics.soft(this, hapticsEnabled)
            }
            "bio" -> onBiometricRequested()
            else -> {
                if (entered.length >= maxLength) return
                entered.append(key)
                renderDots()
                Haptics.soft(this, hapticsEnabled)
                if (entered.length >= 4 && lockManager.hasPin && entered.length == lockManager.pinLength()) {
                    submit()
                }
            }
        }
    }

    private fun submit() {
        val pin = entered.toString()
        if (lockManager.verifyPin(pin.toCharArray())) {
            entered = StringBuilder()
            renderDots()
            messageView.text = ""
            Haptics.confirm(this, hapticsEnabled)
            onUnlocked()
        } else {
            val cooldown = lockManager.remainingCooldownMs()
            entered = StringBuilder()
            renderDots()
            messageView.text = if (cooldown > 0) {
                "Demasiados intentos. Espera ${(cooldown + 999) / 1000} s"
            } else {
                "PIN incorrecto"
            }
            Haptics.reject(this, hapticsEnabled)
        }
    }

    fun notifyBiometricFailed(reason: String) {
        messageView.text = reason
    }

    fun clearMessage() {
        messageView.text = ""
    }
}
