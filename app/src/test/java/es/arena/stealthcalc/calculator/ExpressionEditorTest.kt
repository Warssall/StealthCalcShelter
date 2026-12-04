/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package es.arena.stealthcalc.calculator

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The editor is the only piece of the presenter that runs without Android, so it gets its own
 * suite: cursor handling and implicit multiplication are the source of most calculator bugs.
 */
class ExpressionEditorTest {

    private fun insert(text: String, cursor: Int, insertion: String): Pair<String, Int> =
        ExpressionEditor.insert(text, cursor, insertion)

    @Test
    fun insertAtCursorKeepsCursorAfterInsertion() {
        val (text, cursor) = insert("12+", 2, "3")
        assertEquals("123+", text)
        assertEquals(3, cursor)
    }

    @Test
    fun digitFollowedByParenthesisAddsMultiplication() {
        val (text, _) = insert("2", 1, "(")
        assertEquals("2×(", text)
    }

    @Test
    fun parenthesisAfterClosingParenthesisAddsMultiplication() {
        val (text, _) = insert("(1+2)", 5, "(")
        assertEquals("(1+2)×(", text)
    }

    @Test
    fun piAfterNumberAddsMultiplication() {
        val (text, _) = insert("2", 1, "π")
        assertEquals("2×π", text)
    }

    @Test
    fun functionAfterNumberAddsMultiplication() {
        val (text, _) = insert("2", 1, "sin(")
        assertEquals("2×sin(", text)
    }

    @Test
    fun operatorAfterOperatorDoesNotAddMultiplication() {
        val (text, _) = insert("2+", 2, "(")
        assertEquals("2+(", text)
    }

    @Test
    fun backspaceDeletesWholeFunctionName() {
        val (text, cursor) = ExpressionEditor.deleteBackwards("2+sin(", 6)
        assertEquals("2+", text)
        assertEquals(2, cursor)
    }

    @Test
    fun backspaceDeletesSingleCharacter() {
        val (text, cursor) = ExpressionEditor.deleteBackwards("12", 2)
        assertEquals("1", text)
        assertEquals(1, cursor)
    }

    @Test
    fun backspaceAtStartIsNoOp() {
        val (text, cursor) = ExpressionEditor.deleteBackwards("123", 0)
        assertEquals("123", text)
        assertEquals(0, cursor)
    }

    @Test
    fun openParenthesisCount() {
        assertEquals(0, ExpressionEditor.openParens("(1+2)"))
        assertEquals(1, ExpressionEditor.openParens("(1+2"))
        assertEquals(2, ExpressionEditor.openParens("sin(cos("))
        assertEquals(0, ExpressionEditor.openParens("1+2"))
    }

    @Test
    fun cursorIsClampedToTextLength() {
        val (text, cursor) = insert("12", 99, "3")
        assertEquals("123", text)
        assertEquals(3, cursor)
    }
}
