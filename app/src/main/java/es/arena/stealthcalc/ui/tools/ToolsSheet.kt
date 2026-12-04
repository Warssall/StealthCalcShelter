/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * "Tools" hub: graphing, unit conversion, matrices, equations and the constants library.
 * Every tool is fully functional and runs entirely offline on top of the same exact engine used
 * by the main keypad, so results are consistent between screens.
 */
package es.arena.stealthcalc.ui.tools

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import es.arena.stealthcalc.calculator.AngleUnit
import es.arena.stealthcalc.calculator.ConstantsLibrary
import es.arena.stealthcalc.calculator.EquationSolver
import es.arena.stealthcalc.calculator.Matrix
import es.arena.stealthcalc.calculator.SolveResult
import es.arena.stealthcalc.calculator.UnitConverter
import es.arena.stealthcalc.calculator.UnitDef
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.widgets.GlassCard
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView
import java.math.BigDecimal
import java.math.MathContext

@SuppressLint("ViewConstructor")
class ToolsSheet(
    context: Context,
    private val palette: AppColors,
    private val hapticsEnabled: Boolean,
    private val angleUnit: () -> AngleUnit,
    private val onInsert: (String) -> Unit,
    private val onClose: () -> Unit,
    private val onAnnounce: (String) -> Unit,
) : FrameLayout(context) {

    private val content = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val tabsRow = LinearLayout(context)
    private var currentTab = 0

    private data class Tab(val label: String, val icon: IconKind, val builder: (LinearLayout) -> Unit)

    private val tabs: List<Tab>
        get() = listOf(
            Tab("Gráfica", IconKind.GRAPH) { buildGraphTab(it) },
            Tab("Unidades", IconKind.UNITS) { buildUnitsTab(it) },
            Tab("Matriz", IconKind.MATRIX) { buildMatrixTab(it) },
            Tab("Ecuación", IconKind.EQUATIONS) { buildEquationTab(it) },
            Tab("Constantes", IconKind.CONSTANTS) { buildConstantsTab(it) }
        )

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
            text = "Herramientas"
            setTextColor(palette.textPrimary)
            textSize = 24f
            typeface = Type.display()
        })
        titles.addView(TextView(context).apply {
            text = "Cálculo avanzado · sin conexión"
            setTextColor(palette.textTertiary)
            textSize = 11.5f
        })
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val close = FrameLayout(context).apply {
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

        tabsRow.orientation = LinearLayout.HORIZONTAL
        val scrollTabs = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        scrollTabs.addView(tabsRow)
        root.addView(scrollTabs, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(12f)
        })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, px(10f), 0, px(28f))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        renderTabs()
        selectTab(0)
    }

    private fun renderTabs() {
        tabsRow.removeAllViews()
        val d = resources.displayMetrics.density
        tabs.forEachIndexed { index, tab ->
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val selected = index == currentTab
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(if (selected) withAlpha(palette.accent, 0.16f) else withAlpha(palette.textPrimary, if (palette.dark) 0.05f else 0.035f))
                    if (selected) setStroke((1.2f * d).toInt().coerceAtLeast(1), withAlpha(palette.accent, 0.5f))
                }
                setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
                isClickable = true
                setOnClickListener {
                    Haptics.soft(this, hapticsEnabled)
                    selectTab(index)
                }
            }
            chip.addView(IconView(context, tab.icon).apply {
                tint = if (index == currentTab) palette.accent else palette.textTertiary
            }, LinearLayout.LayoutParams((15 * d).toInt(), (15 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
            chip.addView(TextView(context).apply {
                text = tab.label
                setTextColor(if (index == currentTab) palette.accent else palette.textSecondary)
                textSize = 12.5f
                typeface = Type.title()
            })
            tabsRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8 * d).toInt() })
        }
    }

    private fun selectTab(index: Int) {
        currentTab = index
        renderTabs()
        content.removeAllViews()
        tabs[index].builder(content)
        scroll.scrollTo(0, 0)
    }

    // ------------------------------------------------------------------ graph

    private fun buildGraphTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val expressionInput = styledInput("sin(x)", numberKeyboard = false)
        parent.addView(label("Función de x"))
        parent.addView(expressionInput)
        val windowLabel = TextView(context).apply {
            setTextColor(palette.textTertiary)
            textSize = 11f
            typeface = Type.mono()
            setPadding(px(2f), px(6f), 0, px(6f))
        }
        parent.addView(windowLabel)

        val graph = GraphView(context, palette).apply { hapticsEnabled = this@ToolsSheet.hapticsEnabled }
        graph.onWindowChanged = object : GraphView.OnWindowChanged {
            override fun onChanged(xMin: Double, xMax: Double, yMin: Double, yMax: Double) {
                windowLabel.text = "x ∈ [${fmt(xMin)}, ${fmt(xMax)}]   y ∈ [${fmt(yMin)}, ${fmt(yMax)}]"
            }
        }
        val graphCard = GlassCard(context, radiusDp = 18f).apply {
            setCardColors(palette)
            setPadding(px(6f), px(6f), px(6f), px(6f))
            addView(graph)
        }
        parent.addView(graphCard, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(280f)).apply {
            topMargin = px(4f)
        })

        graph.setExpressions(listOf("sin(x)"))

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(10f), 0, 0)
        }
        controls.addView(secondaryButton("Dibujar") {
            try {
                graph.setExpressions(listOf(expressionInput.text.toString()))
                Haptics.confirm(this, hapticsEnabled)
            } catch (e: Exception) {
                onAnnounce(e.message ?: "Expresión no válida")
            }
        }, LinearLayout.LayoutParams(0, px(44f), 1f).apply { marginEnd = px(6f) })
        controls.addView(secondaryButton("Reiniciar vista") {
            graph.resetToDefault()
            Haptics.soft(this, hapticsEnabled)
        }, LinearLayout.LayoutParams(0, px(44f), 1f).apply { marginEnd = px(6f) })
        controls.addView(secondaryButton("− x") {
            val w = windowOf(windowLabel.text.toString())
            if (w != null) graph.setWindow(w[0] - (w[1] - w[0]) * 0.25, w[1] + (w[1] - w[0]) * 0.25)
        }, LinearLayout.LayoutParams(0, px(44f), 1f).apply { marginEnd = px(6f) })
        controls.addView(secondaryButton("+ x") {
            val w = windowOf(windowLabel.text.toString())
            if (w != null) {
                val pad = (w[1] - w[0]) * 0.2
                graph.setWindow(w[0] + pad, w[1] - pad)
            }
        }, LinearLayout.LayoutParams(0, px(44f), 1f))
        parent.addView(controls)
        parent.addView(hint("Pellizca para hacer zoom · arrastra para mover · doble toque para reiniciar"))
        // Keep the initial label in sync.
        graph.post { graph.onWindowChanged?.onChanged(-10.0, 10.0, -10.0, 10.0) }
    }

    private fun windowOf(label: String): DoubleArray? {
        val match = Regex("x ∈ \\[([-0-9.eE]+), ([-0-9.eE]+)\\]").find(label) ?: return null
        return doubleArrayOf(match.groupValues[1].toDoubleOrNull() ?: return null, match.groupValues[2].toDoubleOrNull() ?: return null)
    }

    // ------------------------------------------------------------------ units

    private fun buildUnitsTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val categories = UnitConverter.categories
        var currentCategory = categories.first()
        var fromUnit: UnitDef = currentCategory.baseUnit
        var toUnit: UnitDef = currentCategory.units.getOrElse(1) { currentCategory.baseUnit }

        val categoryRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val categoryScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(categoryRow)
        }
        parent.addView(label("Magnitud"))
        parent.addView(categoryScroll)

        val input = styledInput("1", numberKeyboard = true)
        val resultView = TextView(context).apply {
            setTextColor(palette.textPrimary)
            textSize = 28f
            typeface = Type.display()
            gravity = Gravity.END
            setPadding(px(16f), px(12f), px(16f), px(12f))
            background = GradientDrawable().apply {
                cornerRadius = px(16f).toFloat()
                setColor(palette.displaySurface)
                setStroke(px(1f).coerceAtLeast(1), palette.glassBorder)
            }
        }
        val conversionLine = TextView(context).apply {
            setTextColor(palette.textTertiary)
            textSize = 11.5f
            gravity = Gravity.END
            setPadding(0, px(6f), px(4f), px(10f))
        }

        var refreshAll: () -> Unit = {}

        val fromPicker = unitPickerRow("De", { fromUnit }) { newUnit ->
            fromUnit = newUnit
            refreshAll()
        }
        val toPicker = unitPickerRow("A", { toUnit }) { newUnit ->
            toUnit = newUnit
            refreshAll()
        }

        fun update() {
            val raw = input.text.toString().replace(',', '.').trim()
            val value = raw.toBigDecimalOrNull()
            if (value == null) {
                resultView.text = "—"
                conversionLine.text = "Introduce un número válido"
                return
            }
            try {
                val converted = UnitConverter.convert(currentCategory.id, fromUnit.id, toUnit.id, value)
                val ctx = MathContext(if (converted.abs() >= BigDecimal.ONE) 16 else 12)
                var text = converted.round(ctx).stripTrailingZeros().toPlainString()
                if (text.length > 22) text = "%.10e".format(java.util.Locale.US, converted.toDouble())
                resultView.text = "$text ${toUnit.symbol}"
                conversionLine.text = hFormat(value) + " ${fromUnit.symbol} = $text ${toUnit.symbol}"
            } catch (e: Exception) {
                resultView.text = "—"
                conversionLine.text = "Conversión no disponible"
            }
        }

        val pickerHost = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fromPicker.attachTo(pickerHost)
        toPicker.attachTo(pickerHost)

        refreshAll = { update() }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = update()
        })

        parent.addView(label("Valor"))
        parent.addView(input)
        parent.addView(pickerHost, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(8f)
        })
        parent.addView(resultView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(12f)
        })
        parent.addView(conversionLine)
        parent.addView(secondaryButton("Insertar resultado en la calculadora") {
            val text = resultView.text.toString().substringBefore(' ')
            if (text.isNotEmpty() && text != "—") {
                onInsert(text)
                onAnnounce("Insertado: $text")
                onClose()
            }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(46f)))

        fun renderCategories() {
            categoryRow.removeAllViews()
            categories.forEach { category ->
                val selected = category.id == currentCategory.id
                val chip = TextView(context).apply {
                    text = category.displayName
                    textSize = 12.5f
                    typeface = Type.title()
                    setTextColor(if (selected) palette.accent else palette.textSecondary)
                    background = GradientDrawable().apply {
                        cornerRadius = 999f
                        setColor(if (selected) withAlpha(palette.accent, 0.16f) else withAlpha(palette.textPrimary, 0.04f))
                    }
                    setPadding((12 * d).toInt(), (7 * d).toInt(), (12 * d).toInt(), (7 * d).toInt())
                    isClickable = true
                    setOnClickListener {
                        currentCategory = category
                        fromUnit = category.baseUnit
                        toUnit = category.units.getOrElse(1) { category.baseUnit }
                        fromPicker.setSelection(fromUnit, category.units + category.baseUnit)
                        toPicker.setSelection(toUnit, category.units + category.baseUnit)
                        renderCategories()
                        update()
                        Haptics.soft(this, hapticsEnabled)
                    }
                }
                categoryRow.addView(chip, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (6 * d).toInt() })
            }
        }

        fromPicker.setSelection(fromUnit, currentCategory.units + currentCategory.baseUnit)
        toPicker.setSelection(toUnit, currentCategory.units + currentCategory.baseUnit)
        renderCategories()
        update()
    }

    private inner class UnitPickerRow(
        private val leading: String,
        private val get: () -> UnitDef,
        private val onSelected: (UnitDef) -> Unit,
    ) {
        private val container = LinearLayout(context)
        private val labelView = TextView(context)
        private var selection: UnitDef? = null
        private var all: List<UnitDef> = emptyList()

        fun setSelection(unit: UnitDef, units: List<UnitDef>) {
            selection = unit
            all = units
            render()
        }

        fun attachTo(parent: LinearLayout) {
            container.orientation = LinearLayout.HORIZONTAL
            container.gravity = Gravity.CENTER_VERTICAL
            val d = resources.displayMetrics.density
            container.setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
            container.background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.05f else 0.03f))
            }
            labelView.text = "$leading · ${get().symbol}"
            labelView.setTextColor(palette.textSecondary)
            labelView.textSize = 13f
            labelView.typeface = Type.body()
            labelView.setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            container.addView(labelView)
            container.isClickable = true
            container.setOnClickListener { showDropdown() }
            parent.addView(container, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * d).toInt()
            })
            render()
        }

        private fun render() {
            labelView.text = "$leading · ${get().symbol}"
        }

        private fun showDropdown() {
            val popup = android.widget.PopupMenu(context, container)
            all.take(40).forEachIndexed { index, unit ->
                popup.menu.add(0, index, index, "${unit.symbol}  —  ${unitName(unit.id)}")
            }
            popup.setOnMenuItemClickListener { item ->
                val unit = all.getOrNull(item.itemId) ?: return@setOnMenuItemClickListener false
                selection = unit
                onSelected(unit)
                Haptics.soft(container, hapticsEnabled)
                true
            }
            popup.show()
        }
    }

    private fun unitPickerRow(leading: String, get: () -> UnitDef, onSelected: (UnitDef) -> Unit): UnitPickerRow =
        UnitPickerRow(leading, get, onSelected)

    @Suppress("unused")
    private fun unusedMathContextHolder() = MathContext.DECIMAL64

    private fun unitName(id: String): String = id.replace('_', ' ').replaceFirstChar { it.uppercase() }

    // ------------------------------------------------------------------ matrix

    private fun buildMatrixTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        parent.addView(label("Matriz A (filas separadas por ; , columnas por ,)"))
        val aInput = styledInput("1,2;3,4")
        parent.addView(aInput)
        parent.addView(label("Matriz B (opcional: solo para A+B, A−B, A·B)"))
        val bInput = styledInput("")
        parent.addView(bInput)

        val resultView = TextView(context).apply {
            setTextColor(palette.textPrimary)
            textSize = 15f
            typeface = Type.mono()
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply {
                cornerRadius = px(14f).toFloat()
                setColor(palette.displaySurface)
                setStroke(px(1f).coerceAtLeast(1), palette.glassBorder)
            }
            text = "—"
        }

        fun run(op: String) {
            try {
                val a = Matrix.parse(aInput.text.toString())
                val b = bInput.text.toString().takeIf { it.isNotBlank() }?.let { Matrix.parse(it) }
                val result: Any = when (op) {
                    "+" -> a + requireNotNull(b) { "La matriz B es obligatoria" }
                    "−" -> a - requireNotNull(b) { "La matriz B es obligatoria" }
                    "·" -> a * requireNotNull(b) { "La matriz B es obligatoria" }
                    "det" -> a.determinant().stripTrailingZeros().toPlainString()
                    "inv" -> a.inverse()
                    "T" -> a.transpose()
                    "tr" -> a.trace().stripTrailingZeros().toPlainString()
                    "I" -> Matrix.identity(a.rows)
                    "A²" -> a.pow(2)
                    else -> a
                }
                resultView.text = when (result) {
                    is Matrix -> result.render().ifEmpty { "(vacía)" }
                    is String -> result
                    else -> result.toString()
                }
                Haptics.confirm(this, hapticsEnabled)
            } catch (e: Exception) {
                resultView.text = "Error: ${e.message}"
                Haptics.reject(this, hapticsEnabled)
            }
        }

        val operations = listOf(
            "A+B" to "+", "A−B" to "−", "A·B" to "·", "det A" to "det", "A⁻¹" to "inv",
            "Aᵀ" to "T", "tr A" to "tr", "A²" to "A²", "I" to "I"
        )
        val opRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val opScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(opRow)
        }
        operations.forEach { (label, op) ->
            val chip = TextView(context).apply {
                text = label
                setTextColor(palette.accent)
                textSize = 12.5f
                typeface = Type.title()
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(withAlpha(palette.accent, 0.10f))
                    setStroke((1 * d).toInt().coerceAtLeast(1), withAlpha(palette.accent, 0.28f))
                }
                setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
                isClickable = true
                setOnClickListener { run(op) }
            }
            opRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6 * d).toInt() })
        }
        parent.addView(label("Operaciones"))
        parent.addView(opScroll)
        parent.addView(resultView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(12f) })
        parent.addView(secondaryButton("Copiar resultado") {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Matriz", resultView.text))
            onAnnounce("Resultado copiado")
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(44f)).apply { topMargin = px(8f) })
        parent.addView(hint("Formato: 1,2,3;4,5,6 = 2 filas × 3 columnas. Se admiten fracciones exactas."))
    }

    // ------------------------------------------------------------------ equations

    private fun buildEquationTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        parent.addView(label("Ecuación (usa x como variable)"))
        val input = styledInput("2x + 3 = 7")
        parent.addView(input)
        val resultView = TextView(context).apply {
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = Type.mono()
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply {
                cornerRadius = px(14f).toFloat()
                setColor(palette.displaySurface)
                setStroke(px(1f).coerceAtLeast(1), palette.glassBorder)
            }
            text = "—"
        }
        parent.addView(resultView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(10f)
        })
        parent.addView(secondaryButton("Resolver") {
            try {
                val solver = EquationSolver(angleUnit())
                val result: SolveResult = solver.solve(input.text.toString())
                val body = if (result.solutions.isEmpty()) {
                    "Sin soluciones en el rango explorado"
                } else {
                    result.solutions.joinToString("   ") { it.display() }
                }
                resultView.text = buildString {
                    append(result.variable).append(" = ").append(body)
                    append("\nMétodo: ").append(result.method)
                    if (!result.notes.isNullOrEmpty()) append("\n").append(result.notes)
                }
                Haptics.confirm(this, hapticsEnabled)
            } catch (e: Exception) {
                resultView.text = "Error: ${e.message}"
                Haptics.reject(this, hapticsEnabled)
            }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(46f)).apply { topMargin = px(8f) })
        parent.addView(hint("Soporta lineales, cuadráticas, complejas y ecuaciones trascendentes (sin, cos, ln, e^x…)."))
        val examples = listOf("x²−5x+6=0", "sin(x)=0.5", "ln(x)=2", "2^x=8", "x^3−2x+1=0")
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(chipRow)
        }
        examples.forEach { example ->
            val chip = TextView(context).apply {
                text = example
                setTextColor(palette.textSecondary)
                textSize = 12f
                typeface = Type.mono()
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(withAlpha(palette.textPrimary, 0.05f))
                }
                setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
                isClickable = true
                setOnClickListener { input.setText(example) }
            }
            chipRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6 * d).toInt() })
        }
        parent.addView(chipScroll)
    }

    // ------------------------------------------------------------------ constants

    private fun buildConstantsTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val all = ConstantsLibrary.all()
        parent.addView(hint("Toca una constante para insertar su valor. Toca el nombre para ver la descripción."))
        all.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { constant ->
                val card = GlassCard(context, radiusDp = 14f).apply {
                    setCardColors(palette)
                    setPadding(px(12f), px(10f), px(12f), px(10f))
                    isClickable = true
                    setOnClickListener {
                        onInsert(constant.value)
                        onAnnounce("Insertado ${constant.symbol}")
                        Haptics.soft(this, hapticsEnabled)
                    }
                }
                val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                column.addView(TextView(context).apply {
                    text = "${constant.symbol}  ${constant.name}"
                    setTextColor(palette.textSecondary)
                    textSize = 11.5f
                    typeface = Type.title()
                    maxLines = 2
                })
                column.addView(TextView(context).apply {
                    text = constant.value + if (constant.unit.isNotEmpty()) " ${constant.unit}" else ""
                    setTextColor(palette.textPrimary)
                    textSize = 12f
                    typeface = Type.mono()
                    maxLines = 2
                })
                card.addView(column)
                row.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = px(8f)
                })
            }
            if (pair.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            parent.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(8f)
            })
        }
    }

    // ------------------------------------------------------------------ primitives

    private fun label(text: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(palette.textTertiary)
            textSize = 11.5f
            letterSpacing = 0.04f
            typeface = Type.title()
            setPadding((2 * d).toInt(), (10 * d).toInt(), 0, (4 * d).toInt())
        }
    }

    private fun hint(text: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(palette.textTertiary)
            textSize = 11f
            typeface = Type.body()
            setPadding((2 * d).toInt(), (10 * d).toInt(), (2 * d).toInt(), 0)
        }
    }

    private fun styledInput(initial: String = "", numberKeyboard: Boolean = false): EditText {
        val d = resources.displayMetrics.density
        return EditText(context).apply {
            setText(initial)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            textSize = 16f
            typeface = Type.mono()
            setSingleLine(true)
            background = GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
                setStroke((1 * d).toInt().coerceAtLeast(1), palette.glassBorder)
            }
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            if (numberKeyboard) {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            }
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
    }

    private fun secondaryButton(text: String, action: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            textSize = 13.5f
            typeface = Type.title()
            background = GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(withAlpha(palette.accent, 0.10f))
                setStroke((1 * d).toInt().coerceAtLeast(1), withAlpha(palette.accent, 0.30f))
            }
            isClickable = true
            setOnClickListener {
                action()
                Haptics.soft(this, hapticsEnabled)
            }
        }
    }

    private fun fmt(v: Double): String = if (kotlin.math.abs(v) >= 1e4 || (kotlin.math.abs(v) < 1e-2 && v != 0.0)) {
        "%.2e".format(java.util.Locale.US, v)
    } else {
        "%.2f".format(java.util.Locale.US, v)
    }

    private fun hFormat(v: BigDecimal): String = v.stripTrailingZeros().toPlainString()
}
