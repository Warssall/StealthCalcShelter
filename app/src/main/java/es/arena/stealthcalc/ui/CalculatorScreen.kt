/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Calculator screen: a modern, gesture friendly implementation of the classic ExactCalculator
 * layout (formula on top, live result below, numeric pad and expandable scientific pad).
 *
 * The screen is a plain View with a programmatic hierarchy so that it can be attached to any
 * Activity, unit-tested and rebuilt at runtime on configuration changes (dark mode, accent…).
 * All interactions are real: every key maps onto the expression grammar, history and the exact
 * engine; the vault trigger is evaluated by [CalculatorPresenter.commit].
 */
package es.arena.stealthcalc.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import es.arena.stealthcalc.calculator.CalculatorPresenter
import es.arena.stealthcalc.calculator.CalculatorSettings
import es.arena.stealthcalc.calculator.EvalOutcome
import es.arena.stealthcalc.calculator.HistoryRepository
import es.arena.stealthcalc.calculator.ExpressionEditor
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Motion
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.widgets.GlassCard
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView

@SuppressLint("ViewConstructor")
class CalculatorScreen(
    context: Context,
    private val palette: AppColors,
    private val settings: CalculatorSettings,
    history: HistoryRepository,
    private val onOpenDrawer: () -> Unit,
    private val onOpenHistory: () -> Unit,
    private val onOpenTools: () -> Unit,
    private val onAnnounce: (String) -> Unit,
) : FrameLayout(context) {

    val presenter = CalculatorPresenter(context, settings, history)

    private val formulaView: TextView
    private val previewView: TextView
    private val resultView: TextView
    private val secondaryView: TextView
    private val memoryBadge: TextView
    private val scientificPad: LinearLayout
    private val numericPad: LinearLayout
    private val angleChip: TextView
    private val modeChip: TextView
    private val padScroll: ScrollView
    private var scientificVisible = false
    private var accentPressedView: View? = null
    private var lastCommitted: String? = null
    private var showingResult = false

    var onRequestVault: (() -> Unit)? = null

    init {
        setBackgroundColor(palette.background)
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // ------------------------------------------------------------- top bar
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10f), px(8f), px(10f), px(4f))
        }
        topBar.addView(iconButton(IconKind.MENU, "Menú") { onOpenDrawer() })
        val titleBlock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6f), 0, 0, 0)
        }
        titleBlock.addView(TextView(context).apply {
            text = "Calculadora"
            setTextColor(palette.textPrimary)
            textSize = 17f
            typeface = Type.title()
        })
        titleBlock.addView(TextView(context).apply {
            text = "Exacta · offline · privada"
            setTextColor(palette.textTertiary)
            textSize = 11f
            typeface = Type.body()
        })
        topBar.addView(titleBlock, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        memoryBadge = TextView(context).apply {
            text = "M"
            setTextColor(palette.accent)
            textSize = 12f
            typeface = Type.title()
            val bg = GradientDrawable().apply {
                cornerRadius = px(8f).toFloat()
                setColor(withAlpha(palette.accent, 0.14f))
            }
            background = bg
            val p = px(7f)
            setPadding(p, px(3f), p, px(3f))
            visibility = if (settings.memory != null) View.VISIBLE else View.GONE
            setOnClickListener { presenter.memoryRecall(); announce("Memoria recuperada") }
        }
        topBar.addView(memoryBadge)
        topBar.addView(iconButton(IconKind.HISTORY, "Historial") { onOpenHistory() })
        topBar.addView(iconButton(IconKind.GRID, "Herramientas") { onOpenTools() })
        root.addView(topBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ------------------------------------------------------------- display
        val displayCard = GlassCard(context, radiusDp = 26f).apply {
            setCardColors(palette)
            setPadding(px(20f), px(18f), px(20f), px(16f))
        }
        val displayColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        angleChip = miniChip(if (settings.angleUnit.name == "DEG") "DEG" else "RAD") {
            settings.angleUnit = if (settings.angleUnit.name == "DEG") {
                es.arena.stealthcalc.calculator.AngleUnit.RAD
            } else {
                es.arena.stealthcalc.calculator.AngleUnit.DEG
            }
            angleChip.text = if (settings.angleUnit.name == "DEG") "DEG" else "RAD"
            presenter.angleUnit = settings.angleUnit
            Haptics.soft(this, settings.hapticsEnabled)
        }
        modeChip = miniChip("f(x)") { toggleScientific() }
        chipsRow.addView(angleChip)
        chipsRow.addView(space(px(6f)))
        chipsRow.addView(modeChip)
        chipsRow.addView(LinearLayout(context).apply { }, LinearLayout.LayoutParams(0, 1, 1f))
        chipsRow.addView(miniChip(if (settings.precision <= 15) "15 díg." else "${settings.precision} díg.") {
            settings.precision = if (settings.precision >= 30) 8 else settings.precision + 4
            presenter.setText(presenter.text, presenter.cursor)
            announce("Precisión: ${settings.precision} dígitos")
        })
        displayColumn.addView(chipsRow)

        formulaView = TextView(context).apply {
            setTextColor(palette.textTertiary)
            textSize = 17f
            typeface = Type.body()
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.START
            gravity = Gravity.END
            setPadding(0, px(10f), 0, px(2f))
            isClickable = true
            setOnLongClickListener { presenter.copyExpressionToClipboard(); true }
        }
        displayColumn.addView(formulaView)

        previewView = TextView(context).apply {
            setTextColor(withAlpha(palette.textSecondary, 0.85f))
            textSize = 22f
            typeface = Type.display()
            gravity = Gravity.END
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.START
            setPadding(0, 0, 0, px(2f))
            visibility = View.GONE
        }
        displayColumn.addView(previewView)

        resultView = TextView(context).apply {
            setTextColor(palette.textPrimary)
            textSize = 42f
            typeface = Type.display()
            gravity = Gravity.END
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.START
            setPadding(0, px(2f), 0, 0)
            isClickable = true
            setOnLongClickListener {
                presenter.copyResultToClipboard()
                announce("Resultado copiado")
                true
            }
        }
        displayColumn.addView(resultView)

        secondaryView = TextView(context).apply {
            setTextColor(palette.textTertiary)
            textSize = 13f
            typeface = Type.mono()
            gravity = Gravity.END
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.START
            visibility = View.GONE
        }
        displayColumn.addView(secondaryView)

        displayCard.addView(displayColumn)
        root.addView(displayCard, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = px(14f); rightMargin = px(14f); topMargin = px(6f)
        })

        // ------------------------------------------------------------- pads
        padScroll = ScrollView(context).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(0, px(8f), 0, px(6f))
        }
        val padContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12f), 0, px(12f), px(10f))
        }

        scientificPad = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        buildScientificPad(scientificPad)
        padContainer.addView(scientificPad)

        val memoryRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(4f), 0, px(6f))
        }
        listOf(
            "MC" to { presenter.memoryClear() },
            "MR" to { presenter.memoryRecall(); announce("Memoria recuperada") },
            "M+" to { presenter.memoryAdd(); announce("Añadido a memoria") },
            "M−" to { presenter.memorySubtract(); announce("Restado en memoria") },
            "MS" to { presenter.memoryStore(); announce("Guardado en memoria") }
        ).forEach { (label, action) ->
            memoryRow.addView(memoryKey(label, action), LinearLayout.LayoutParams(0, px(40f), 1f).apply { marginEnd = px(6f) })
        }
        padContainer.addView(memoryRow)

        numericPad = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        buildNumericPad(numericPad)
        padContainer.addView(numericPad)

        padScroll.addView(padContainer)
        root.addView(padScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        presenter.listener = object : CalculatorPresenter.Listener {
            override fun onExpressionChanged(text: String, cursor: Int) {
                if (!showingResult) {
                    formulaView.text = if (text.isEmpty()) "0" else text
                }
                memoryBadge.visibility = if (settings.memory != null) View.VISIBLE else View.GONE
            }

            override fun onPreview(outcome: EvalOutcome?) {
                if (showingResult) return
                if (outcome == null || outcome.primary.isEmpty()) {
                    previewView.visibility = View.GONE
                    if (presenter.lastOutcome == null && resultView.text.isEmpty()) resultView.text = "0"
                } else {
                    previewView.visibility = if (outcome.primary == formulaView.text.toString()) View.GONE else View.VISIBLE
                    previewView.text = "= ${outcome.primary}"
                }
            }

            override fun onCommitted(outcome: EvalOutcome) {
                if (outcome.isError) {
                    resultView.text = outcome.errorMessage ?: "Error"
                    resultView.setTextColor(palette.danger)
                    secondaryView.visibility = View.GONE
                    Haptics.reject(this@CalculatorScreen, settings.hapticsEnabled)
                    return
                }
                resultView.setTextColor(palette.textPrimary)
                resultView.text = outcome.primary
                animateResult()
                if (outcome.secondary != null) {
                    secondaryView.visibility = View.VISIBLE
                    secondaryView.text = outcome.secondary
                } else {
                    secondaryView.visibility = View.GONE
                }
                previewView.visibility = View.GONE
                Haptics.confirm(this@CalculatorScreen, settings.hapticsEnabled)
            }

            override fun onMemoryChanged(value: es.arena.stealthcalc.calculator.CalcValue?) {
                memoryBadge.visibility = if (value != null) View.VISIBLE else View.GONE
            }

            override fun onAnnounce(message: String) {
                onAnnounce(message)
            }
        }
        presenter.restore()
        val restored: EvalOutcome? = presenter.lastOutcome
        if (restored != null && !restored.isError && !restored.primary.isEmpty()) {
            resultView.text = restored.primary
            if (presenter.text.isEmpty() && restored.expression.isNotEmpty()) {
                formulaView.text = restored.expression
                showingResult = true
                lastCommitted = restored.expression
            }
        }
    }

    // ------------------------------------------------------------------ pads

    private fun buildNumericPad(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val keyHeight = px(62f)

        fun row(vararg keys: Triple<String, KeyKind, () -> Unit>) {
            val rowView = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((label, kind, action) in keys) {
                rowView.addView(
                    keyButton(label, kind, action),
                    LinearLayout.LayoutParams(0, keyHeight, 1f).apply {
                        marginStart = px(3f); marginEnd = px(3f); topMargin = px(3f); bottomMargin = px(3f)
                    }
                )
            }
            parent.addView(rowView)
        }

        row(
            Triple("AC", KeyKind.FUNCTION) { presenter.clear() },
            Triple("()", KeyKind.FUNCTION) { smartParens() },
            Triple("%", KeyKind.FUNCTION) { insert("%") },
            Triple("÷", KeyKind.OPERATOR) { insert("÷") }
        )
        row(
            Triple("7", KeyKind.DIGIT) { insert("7") },
            Triple("8", KeyKind.DIGIT) { insert("8") },
            Triple("9", KeyKind.DIGIT) { insert("9") },
            Triple("×", KeyKind.OPERATOR) { insert("×") }
        )
        row(
            Triple("4", KeyKind.DIGIT) { insert("4") },
            Triple("5", KeyKind.DIGIT) { insert("5") },
            Triple("6", KeyKind.DIGIT) { insert("6") },
            Triple("−", KeyKind.OPERATOR) { insert("-") }
        )
        row(
            Triple("1", KeyKind.DIGIT) { insert("1") },
            Triple("2", KeyKind.DIGIT) { insert("2") },
            Triple("3", KeyKind.DIGIT) { insert("3") },
            Triple("+", KeyKind.OPERATOR) { insert("+") }
        )
        row(
            Triple("+/-", KeyKind.FUNCTION) { negate() },
            Triple("0", KeyKind.DIGIT) { insert("0") },
            Triple(".", KeyKind.DIGIT) { insert(".") },
            Triple("=", KeyKind.EQUALS) { commit() }
        )
        row(
            Triple("( )", KeyKind.FUNCTION) { smartParens() },
            Triple("π", KeyKind.FUNCTION) { insert("π") },
            Triple("e", KeyKind.FUNCTION) { insert("e") },
            Triple("⌫", KeyKind.OPERATOR_ALT) { presenter.backspace() }
        )
    }

    private fun buildScientificPad(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val rows = listOf(
            listOf("sin" to "sin(", "cos" to "cos(", "tan" to "tan(", "x²" to "^2"),
            listOf("asin" to "asin(", "acos" to "acos(", "atan" to "atan(", "xʸ" to "^"),
            listOf("ln" to "ln(", "log" to "log(", "eˣ" to "exp(", "√" to "√("),
            listOf("x!" to "!", "1/x" to "1/(", "|x|" to "abs(", "10ˣ" to "10^"),
            listOf("i" to "i", "Re" to "re(", "Im" to "im(", "Arg" to "arg("),
            listOf("gcd" to "gcd(", "lcm" to "lcm(", "sinh" to "sinh(", "cosh" to "cosh("),
            listOf("tanh" to "tanh(", "⌊x⌋" to "floor(", "⌈x⌉" to "ceil(", "round" to "round(")
        )
        for (rowKeys in rows) {
            val rowView = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((label, insertText) in rowKeys) {
                val key = keyButton(label, KeyKind.SCIENTIFIC, { insert(insertText) })
                rowView.addView(
                    key,
                    LinearLayout.LayoutParams(0, px(46f), 1f).apply {
                        marginStart = px(3f); marginEnd = px(3f); topMargin = px(2f); bottomMargin = px(2f)
                    }
                )
            }
            parent.addView(rowView)
        }
    }

    private enum class KeyKind { DIGIT, OPERATOR, OPERATOR_ALT, FUNCTION, SCIENTIFIC, EQUALS, MEMORY }

    private fun insert(text: String) {
        beginFreshCalculationIfNeeded()
        presenter.insert(text)
        Haptics.soft(this, settings.hapticsEnabled)
    }

    private fun negate() {
        // Toggle a leading minus sign of the current number (or wrap the selection in a negative).
        val text = presenter.text
        if (text.isEmpty()) { insert("-"); return }
        presenter.setText("(-($text))")
        Haptics.soft(this, settings.hapticsEnabled)
    }

    private fun smartParens() {
        val open = ExpressionEditor.openParens(presenter.text)
        val last = presenter.text.lastOrNull()
        if (open > 0 && (last?.isDigit() == true || last == ')' || last == 'π' || last == 'e' || last == '!')) {
            insert(")")
        } else {
            insert("(")
        }
    }

    private fun commit() {
        if (presenter.text.isBlank()) {
            // "=" again: continue with the previous result, like every calculator does.
            if (!presenter.useLastResult()) return
            return
        }
        val expression = presenter.text
        val outcome = presenter.commit { raw -> runVaultTrigger(raw) }
        if (outcome.isError) {
            // Keep the expression visible so the user can fix it; the listener paints the error.
            return
        }
        if (outcome.primary.isEmpty()) return
        // The finished operation stays visible above the result until the next key press, which
        // clears it (classic handheld behaviour) and starts a fresh expression.
        lastCommitted = expression
        formulaView.text = expression
        resultView.text = outcome.primary
        presenter.clear()
        showingResult = true
    }

    /** A new key press after "=" starts a fresh calculation. */
    private fun beginFreshCalculationIfNeeded() {
        if (!showingResult) return
        showingResult = false
        lastCommitted = null
        formulaView.text = ""
        previewView.visibility = View.GONE
    }

    /**
     * The discreet access gate is wired by [CalculatorActivity]: pressing "=" on the user's secret
     * sequence opens the private environment. Returning true swallows the sequence from the
     * history, exactly like the previous version.
     */
    private var vaultTrigger: ((String) -> Boolean)? = null

    fun setVaultTrigger(trigger: (String) -> Boolean) {
        vaultTrigger = trigger
    }

    private fun runVaultTrigger(raw: String): Boolean = vaultTrigger?.invoke(raw) ?: false

    private fun animateResult() {
        resultView.alpha = 0.2f
        resultView.animate().alpha(1f).setDuration(Motion.MEDIUM.toLong()).start()
        resultView.scaleX = 0.96f
        resultView.scaleY = 0.96f
        resultView.animate().scaleX(1f).scaleY(1f).setDuration(Motion.MEDIUM.toLong()).start()
    }

    fun toggleScientific() {
        scientificVisible = !scientificVisible
        if (scientificVisible) {
            scientificPad.visibility = View.VISIBLE
            scientificPad.alpha = 0f
            scientificPad.animate().alpha(1f).setDuration(Motion.MEDIUM.toLong()).start()
            modeChip.text = "f(x) ✓"
            modeChip.setTextColor(palette.accent)
        } else {
            scientificPad.animate().alpha(0f).setDuration(Motion.FAST.toLong()).withEndAction {
                scientificPad.visibility = View.GONE
            }.start()
            modeChip.text = "f(x)"
            modeChip.setTextColor(palette.textTertiary)
        }
        if (scientificVisible) padScroll.post { padScroll.fullScroll(View.FOCUS_DOWN) }
        Haptics.soft(this, settings.hapticsEnabled)
    }

    fun setExpression(text: String) = presenter.setText(text)

    // ------------------------------------------------------------------ key widgets

    private fun keyButton(label: String, kind: KeyKind, action: () -> Unit): View {
        val ctx = context
        val d = resources.displayMetrics.density
        val view = TextView(ctx).apply {
            text = label
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setTextColor(
                when (kind) {
                    KeyKind.DIGIT -> palette.textPrimary
                    KeyKind.OPERATOR, KeyKind.OPERATOR_ALT -> palette.accent
                    KeyKind.EQUALS -> palette.onAccent
                    KeyKind.FUNCTION -> palette.textSecondary
                    KeyKind.SCIENTIFIC -> palette.textSecondary
                    KeyKind.MEMORY -> palette.accent
                }
            )
            textSize = when (kind) {
                KeyKind.DIGIT -> 22f
                KeyKind.OPERATOR, KeyKind.OPERATOR_ALT -> 23f
                KeyKind.SCIENTIFIC -> 14f
                KeyKind.FUNCTION, KeyKind.MEMORY -> 15f
                KeyKind.EQUALS -> 24f
            }
            typeface = when (kind) {
                KeyKind.SCIENTIFIC, KeyKind.MEMORY -> Type.body()
                else -> Type.title()
            }
        }
        val radius = (18 * d)
        val base = GradientDrawable().apply {
            cornerRadius = radius
            setColor(
                when (kind) {
                    KeyKind.DIGIT -> palette.keySurface
                    KeyKind.OPERATOR -> palette.operatorSurface
                    KeyKind.OPERATOR_ALT -> withAlpha(palette.textPrimary, if (palette.dark) 0.08f else 0.05f)
                    KeyKind.FUNCTION -> withAlpha(palette.textPrimary, if (palette.dark) 0.05f else 0.035f)
                    KeyKind.SCIENTIFIC -> withAlpha(palette.accent, 0.08f)
                    KeyKind.EQUALS -> palette.accent
                    KeyKind.MEMORY -> Color.TRANSPARENT
                }
            )
            if (kind != KeyKind.EQUALS && kind != KeyKind.MEMORY) setStroke(1, palette.glassBorder)
        }
        view.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(withAlpha(palette.accent, 0.22f)),
            base,
            null
        )
        if (kind == KeyKind.EQUALS) {
            view.elevation = 4f * d
            view.stateListAnimator = null
        }
        view.setOnClickListener {
            action()
            if (kind != KeyKind.EQUALS) Haptics.soft(this, settings.hapticsEnabled)
        }
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        }
        return view
    }

    private fun miniChip(label: String, action: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextColor(palette.textTertiary)
        textSize = 11f
        typeface = Type.title()
        val d = resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
            setStroke((1 * d).toInt(), palette.glassBorder)
        }
        background = bg
        setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        isClickable = true
        setOnClickListener { action() }
    }

    private fun memoryKey(label: String, action: () -> Unit): View = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(palette.accent)
        textSize = 13f
        typeface = Type.title()
        val d = resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            cornerRadius = 12 * d
            setColor(withAlpha(palette.accent, 0.08f))
            setStroke((1 * d).toInt(), withAlpha(palette.accent, 0.22f))
        }
        background = bg
        isClickable = true
        setOnClickListener { action(); Haptics.soft(this@CalculatorScreen, settings.hapticsEnabled) }
    }

    private fun iconButton(kind: IconKind, description: String, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        val size = (42 * d).toInt()
        val button = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginStart = (4 * d).toInt(); marginEnd = (4 * d).toInt()
            }
            isClickable = true
            contentDescription = description
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(withAlpha(palette.accent, 0.20f)),
                GradientDrawable().apply {
                    cornerRadius = 14 * d
                    setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
                },
                null
            )
            setOnClickListener { action(); Haptics.soft(this, settings.hapticsEnabled) }
        }
        val icon = IconView(context, kind).apply { tint = palette.textSecondary }
        val pad = (11 * d).toInt()
        button.addView(icon, FrameLayout.LayoutParams(size - 2 * pad, size - 2 * pad, Gravity.CENTER))
        return button
    }

    // ------------------------------------------------------------------ helpers

    private fun space(widthPx: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    private fun announce(message: String) {
        onAnnounce(message)
        Haptics.confirm(this, settings.hapticsEnabled)
    }

    /** Lightweight toast-like feedback used by the hosting activity. */
    fun showTransientMessage(message: String) {
        previewView.visibility = View.VISIBLE
        previewView.text = message
        previewView.alpha = 0f
        previewView.animate().alpha(1f).setDuration(Motion.FAST.toLong()).withEndAction {
            previewView.postDelayed({
                previewView.animate().alpha(0f).setDuration(Motion.FAST.toLong()).withEndAction {
                    previewView.visibility = View.GONE
                    previewView.alpha = 1f
                }.start()
            }, 1400)
        }.start()
    }

    /** Rebuilds dynamic colors after a theme/accent change without recreating the presenter. */
    fun rebindColors(newColors: AppColors) {
        setBackgroundColor(newColors.background)
        resultView.setTextColor(newColors.textPrimary)
        formulaView.setTextColor(newColors.textTertiary)
        previewView.setTextColor(withAlpha(newColors.textSecondary, 0.85f))
        secondaryView.setTextColor(newColors.textTertiary)
    }

    fun focusExpression() {
        formulaView.requestFocus()
    }
}
