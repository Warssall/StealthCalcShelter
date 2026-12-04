/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Calculator presenter: the single place where editing state, evaluation, formatting and history
 * persistence meet.  The UI layer (an Activity with custom views) only renders state and forwards
 * intents, which keeps the calculator fully testable without an Android emulator.
 */
package es.arena.stealthcalc.calculator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.math.BigDecimal
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Result of one evaluation, ready to be rendered. */
data class EvalOutcome(
    val expression: String,
    val primary: String,
    val secondary: String?,
    val exact: Boolean,
    val isError: Boolean = false,
    val errorMessage: String? = null,
    val numericValue: CalcValue? = null
)

/** Text-editing helpers shared with the keypad. */
object ExpressionEditor {

    private val FUNCTION_BEFORE_CURSOR = Regex("(sin|cos|tan|asin|acos|atan|ln|log|exp|log2|√|sqrt|abs|round|floor|ceil|sinh|cosh|tanh|gcd|lcm|cbrt)\\s*\\(")

    private val OPENING = setOf('(', '√', 's', 'c', 't', 'a', 'l', 'e', 'g')

    /** Inserts [text] at [cursor] returning the new (text, cursor) pair. */
    fun insert(text: String, cursor: Int, insertion: String): Pair<String, Int> {
        val pos = cursor.coerceIn(0, text.length)
        val before = text.substring(0, pos)
        val after = text.substring(pos)
        var insert = insertion
        // Implicit multiplication: a digit/constant immediately followed by "(" or a number.
        if (insert.isNotEmpty()) {
            val last = before.lastOrNull()
            val first = insert.first()
            val needsMultiply = when {
                last == null -> false
                (last.isDigit() || last == ')' || last == 'π' || last == 'e') &&
                    (first == '(' || first.isLetter() && first != 'E') -> true
                first == 'π' || (first in listOf('s', 'c', 't', 'a', 'l', 'e', 'g') && insert.length > 1) ->
                    last.isDigit() || last == ')' || last == 'π' || last == 'e' || last == '!'
                else -> false
            }
            if (needsMultiply) insert = "×$insert"
        }
        val newText = before + insert + after
        return newText to pos + insert.length
    }

    fun deleteBackwards(text: String, cursor: Int): Pair<String, Int> {
        if (cursor <= 0 || text.isEmpty()) return text to 0
        val pos = cursor.coerceIn(0, text.length)
        val before = text.substring(0, pos)
        val after = text.substring(pos)
        val match = FUNCTION_BEFORE_CURSOR.find(before)
        val cut = if (match != null && match.range.last == before.length - 1) match.value.length else 1
        val newBefore = before.dropLast(cut)
        return newBefore + after to newBefore.length
    }

    fun clear(): Pair<String, Int> = "" to 0

    /** Number of currently unclosed parentheses (used to auto-close on "="). */
    fun openParens(text: String): Int = text.count { it == '(' } - text.count { it == ')' }

    /** Replaces unicode operators with engine-friendly ASCII where needed by the exact engine. */
    fun toEngineText(text: String): String = text
}

/**
 * Main calculator model. Owns:
 *  * the current expression and cursor,
 *  * live preview evaluation (debounced, background thread, cancellation-safe),
 *  * committed evaluation with exact-engine rendering,
 *  * the history database and the memory register.
 */
class CalculatorPresenter(
    private val context: Context,
    private val settings: CalculatorSettings,
    private val history: HistoryRepository,
) {
    interface Listener {
        fun onExpressionChanged(text: String, cursor: Int)
        fun onPreview(outcome: EvalOutcome?)
        fun onCommitted(outcome: EvalOutcome)
        fun onMemoryChanged(value: CalcValue?)
        fun onAnnounce(message: String)
    }

    var listener: Listener? = null

    var text: String = settings.lastExpression
        private set
    var cursor: Int = text.length
        private set

    var lastOutcome: EvalOutcome? = settings.lastResult.takeIf { it.isNotEmpty() }?.let {
        EvalOutcome(settings.lastExpression, it, null, exact = false)
    }
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "calculator-preview").apply { isDaemon = true }
    }
    private val previewGeneration = AtomicInteger(0)
    private var previewRunnable: Runnable? = null

    var angleUnit: AngleUnit
        get() = settings.angleUnit
        set(value) {
            settings.angleUnit = value
            schedulePreview(immediate = true)
        }

    fun restore() {
        listener?.onExpressionChanged(text, cursor)
        schedulePreview(immediate = true)
    }

    // ------------------------------------------------------------------ editing

    fun insert(insertion: String) {
        if (text.length > MAX_LENGTH) return
        val (newText, newCursor) = ExpressionEditor.insert(text, cursor, insertion)
        text = clamp(newText)
        cursor = newCursor.coerceAtMost(text.length)
        persistDraft()
        emit()
        schedulePreview()
    }

    fun backspace(longPress: Boolean = false) {
        if (text.isEmpty()) return
        if (longPress) {
            text = ""; cursor = 0
        } else {
            val (t, c) = ExpressionEditor.deleteBackwards(text, cursor)
            text = t
            cursor = c
        }
        persistDraft()
        emit()
        schedulePreview()
    }

    fun clear() {
        text = ""; cursor = 0
        persistDraft()
        emit()
        schedulePreview(immediate = true)
    }

    fun setText(newText: String, newCursor: Int = newText.length) {
        text = clamp(newText)
        cursor = newCursor.coerceIn(0, text.length)
        persistDraft()
        emit()
        schedulePreview()
    }

    fun moveCursor(delta: Int) {
        cursor = (cursor + delta).coerceIn(0, text.length)
        listener?.onExpressionChanged(text, cursor)
    }

    /** Replaces the current expression with the result of the last evaluation. */
    fun useLastResult(): Boolean {
        val outcome = lastOutcome ?: return false
        if (outcome.isError) return false
        setText(outcome.primary.replace('−', '-'))
        return true
    }

    /**
     * Commits the current expression: evaluates it, stores the history entry and lifts the result
     * to [lastOutcome] so that it can be reused by the next operation.
     */
    fun commit(vaultTrigger: ((String) -> Boolean)? = null): EvalOutcome {
        val expr = if (ExpressionEditor.openParens(text) > 0) text + ")".repeat(ExpressionEditor.openParens(text)) else text
        // The discreet access gate hooks in here: it sees the raw formula and, if it matches the
        // user's secret sequence, the UI opens the private environment without any visible hint.
        if (vaultTrigger != null && text.isNotBlank() && vaultTrigger(text)) {
            clear()
            return EvalOutcome(text, "", null, exact = false)
        }
        val outcome = evaluate(expr)
        lastOutcome = outcome
        if (!outcome.isError) {
            history.add(
                HistoryEntry(
                    id = 0,
                    expression = text,
                    result = outcome.primary,
                    timestamp = System.currentTimeMillis(),
                    exact = outcome.exact
                )
            )
            settings.lastResult = outcome.primary
        }
        listener?.onCommitted(outcome)
        return outcome
    }

    fun evaluate(expression: String): EvalOutcome {
        if (expression.isBlank()) return EvalOutcome("", "", null, false, isError = false)
        val exactOutcome = try {
            evaluateExact(expression)
        } catch (_: Throwable) {
            null
        }
        if (exactOutcome != null) return exactOutcome
        // Fallback: double-precision/ complex engine (always available, also for very large input)
        return try {
            val engine = TextExpressionEngine(angleUnit, settings.implicitMultiplication)
            val value = engine.evaluate(expression)
            EvalOutcome(
                expression = expression,
                primary = NumFormat.format(value, settings.precision, settings.scientificNotation),
                secondary = null,
                exact = value.isExact,
                numericValue = value
            )
        } catch (e: CalcException) {
            EvalOutcome(expression, "", null, false, isError = true, errorMessage = errorMessage(e))
        } catch (e: Exception) {
            EvalOutcome(expression, "", null, false, isError = true, errorMessage = "No se pudo calcular la expresión")
        }
    }

    /** High precision path through the reconstructed AOSP engine. */
    private fun evaluateExact(expression: String): EvalOutcome? {
        if (expression.length > 240) return null
        val value = try {
            ExactEngine.evaluate(expression, angleUnit != AngleUnit.RAD)
        } catch (e: CalcException) {
            if (e.kind == CalcErrorKind.DIVISION_BY_ZERO) {
                return EvalOutcome(expression, "", null, false, isError = true, errorMessage = errorMessage(e))
            }
            return null
        } catch (_: Throwable) {
            return null
        }
        val nice = try { value.toNiceString() } catch (_: Throwable) { null }
        val truncated = try {
            value.toStringTruncated(settings.precision.coerceIn(2, 30))
        } catch (_: Throwable) {
            null
        }
        val primary = when {
            nice != null && nice.isNotBlank() && !nice.contains("NaN") -> nice
            truncated != null -> cleanTruncated(truncated)
            else -> return null
        }
        val rational = try { value.boundedRationalValue() } catch (_: Throwable) { null }
        val exact = rational != null
        val secondary = when {
            !exact && truncated != null -> cleanTruncated(truncated)
            exact && truncated != null && cleanTruncated(truncated) != primary -> cleanTruncated(truncated)
            else -> null
        }?.let { if (it == primary) null else it }
        val numeric: CalcValue? = try {
            val bi = value.bigIntegerValue()
            when {
                bi != null -> CalcValue.Real(BigDecimal(bi))
                rational != null -> CalcValue.Approx(rational.doubleValue())
                else -> {
                    val d = value.doubleValue()
                    if (d.isFinite()) CalcValue.Approx(d) else null
                }
            }
        } catch (_: Throwable) {
            null
        }
        return EvalOutcome(expression, primary, secondary, exact, numericValue = numeric)
    }

    private fun cleanTruncated(s: String): String {
        var v = s
        if (v.contains('.')) v = v.trimEnd('0').trimEnd('.')
        if (v.endsWith(".")) v = v.dropLast(1)
        return v.replace('-', '−')
    }

    fun errorMessage(e: CalcException): String = when (e.kind) {
        CalcErrorKind.SYNTAX -> "Expresión no válida"
        CalcErrorKind.DIVISION_BY_ZERO -> "División entre cero"
        CalcErrorKind.DOMAIN -> "Fuera del dominio de la función"
        CalcErrorKind.OVERFLOW -> "Resultado demasiado grande"
        CalcErrorKind.NON_REAL -> "El resultado no es un número real"
        CalcErrorKind.UNSUPPORTED -> "Operación no admitida"
        CalcErrorKind.INTERNAL -> "Error interno de cálculo"
    }

    // ------------------------------------------------------------------ memory & clipboard

    fun memoryAdd() = updateMemory { current ->
        val value = resultValue() ?: return@updateMemory current
        if (current == null) value else addValues(current, value)
    }

    fun memorySubtract() = updateMemory { current ->
        val value = resultValue() ?: return@updateMemory current
        if (current == null) negateValue(value) else addValues(current, negateValue(value))
    }

    fun memoryStore() = updateMemory { resultValue() }

    fun memoryRecall() {
        val mem = settings.memory ?: return
        val textValue = when (mem) {
            is CalcValue.Real -> mem.decimal.stripTrailingZeros().toPlainString()
            is CalcValue.Approx -> NumFormat.short(mem.number).replace('−', '-')
            is CalcValue.Cplx -> return
        }
        if (openParensOpen()) {
            setText(this.text + textValue)
        } else {
            setText(textValue)
        }
    }

    fun memoryClear() = updateMemory { null }

    private fun openParensOpen(): Boolean = false

    private fun updateMemory(block: (CalcValue?) -> CalcValue?) {
        val newValue = block(settings.memory)
        settings.memory = newValue
        listener?.onMemoryChanged(newValue)
    }

    fun copyResultToClipboard(label: String = "Resultado") {
        val outcome = lastOutcome ?: return
        if (outcome.primary.isEmpty()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, outcome.primary.replace('−', '-'))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
        listener?.onAnnounce("Resultado copiado")
    }

    fun copyExpressionToClipboard() {
        if (text.isEmpty()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Expresión", text))
        listener?.onAnnounce("Expresión copiada")
    }

    fun pasteFromClipboard(): Boolean {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return false
        if (clip.itemCount == 0) return false
        val raw = clip.getItemAt(0).coerceToText(context).toString()
        val sanitized = sanitizePasted(raw)
        if (sanitized.isBlank()) return false
        insert(sanitized)
        return true
    }

    /** Converts a pasted unicode expression into the calculator's own symbols and rejects junk. */
    fun sanitizePasted(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw.take(MAX_LENGTH)) {
            when (ch) {
                in '0'..'9', '+', '-', '*', '/', '(', ')', '.', '^', '!', '%' -> sb.append(ch)
                '−' -> sb.append('-')
                '×', 'x', 'X' -> sb.append('×')
                '÷' -> sb.append('÷')
                'π' -> sb.append('π')
                '²' -> sb.append('²')
                '√' -> sb.append('√')
                'e', 'E' -> sb.append('e')
                'i' -> sb.append('i')
                ' ' -> Unit
                else -> Unit
            }
        }
        return sb.toString()
    }

    private fun resultValue(): CalcValue? = lastOutcome?.numericValue ?: lastOutcome?.primary?.let { p ->
        CalcValueCodec.decode(CalcValueCodec.encode(CalcValue.Real(BigDecimal.ZERO)))?.takeIf { false } ?: run {
            try { CalcValue.Real(BigDecimal(p.replace('−', '-'))) } catch (_: NumberFormatException) { null }
        }
    }

    private fun addValues(a: CalcValue, b: CalcValue): CalcValue = when {
        a is CalcValue.Real && b is CalcValue.Real -> CalcValue.Real(a.decimal.add(b.decimal))
        else -> CalcValue.Approx(a.toDouble() + b.toDouble())
    }

    private fun negateValue(v: CalcValue): CalcValue = when (v) {
        is CalcValue.Real -> CalcValue.Real(v.decimal.negate())
        is CalcValue.Approx -> CalcValue.Approx(-v.number)
        is CalcValue.Cplx -> CalcValue.Cplx(Complex(-v.number.re, -v.number.im))
    }

    // ------------------------------------------------------------------ preview

    private fun schedulePreview(immediate: Boolean = false) {
        previewRunnable?.let { mainHandler.removeCallbacks(it) }
        val generation = previewGeneration.incrementAndGet()
        val runnable = Runnable {
            val snapshot = text
            if (snapshot.isBlank()) {
                listener?.onPreview(null)
                return@Runnable
            }
            worker.execute {
                val preview = previewFor(snapshot)
                if (previewGeneration.get() != generation) return@execute
                mainHandler.post {
                    if (previewGeneration.get() == generation) listener?.onPreview(preview)
                }
            }
        }
        previewRunnable = runnable
        mainHandler.postDelayed(runnable, if (immediate) 0L else PREVIEW_DELAY_MS)
    }

    private fun previewFor(expression: String): EvalOutcome? = try {
        val closed = if (ExpressionEditor.openParens(expression) > 0) {
            expression + ")".repeat(ExpressionEditor.openParens(expression))
        } else expression
        val engine = TextExpressionEngine(angleUnit, settings.implicitMultiplication)
        val value = engine.evaluate(closed)
        EvalOutcome(
            expression = expression,
            primary = NumFormat.format(value, settings.precision, settings.scientificNotation),
            secondary = null,
            exact = value.isExact,
            numericValue = value
        )
    } catch (_: Exception) {
        null
    }

    private fun emit() {
        listener?.onExpressionChanged(text, cursor)
    }

    private fun persistDraft() {
        settings.lastExpression = text
    }

    private fun clamp(s: String): String = if (s.length > MAX_LENGTH) s.substring(0, MAX_LENGTH) else s

    fun shutdown() {
        previewGeneration.incrementAndGet()
        worker.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val PREVIEW_DELAY_MS = 130L
        private const val MAX_LENGTH = 512
    }
}
