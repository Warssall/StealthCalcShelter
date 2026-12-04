/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Pure text editing for the expression field.  Kept free of Android imports so that cursor handling
 * and implicit multiplication can be unit-tested on the JVM (see ExpressionEditorTest).
 */
package es.arena.stealthcalc.calculator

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
