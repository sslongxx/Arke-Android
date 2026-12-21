package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditHistoryTest {
    @Test
    fun undoAndRedoRoundTrip() {
        val history = TextEditHistory()
        val edit = TextEdit(2, "c", "XYZ")
        history.record(edit, now = 1_000)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        val undone = history.undo()!!
        assertEquals("abXYZdef", applyTextEdit("abcdef", edit))
        assertEquals("abcdef", applyTextEdit("abXYZdef", undone))
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)

        val redone = history.redo()!!
        assertEquals("abXYZdef", applyTextEdit("abcdef", redone))
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun consecutiveTypingMergesIntoOneStep() {
        val history = TextEditHistory()
        history.record(TextEdit(0, "", "a"), now = 0)
        history.record(TextEdit(1, "", "b"), now = 300)
        history.record(TextEdit(2, "", "c"), now = 600)
        val undone = history.undo()!!
        assertEquals("abc", undone.removed)
        assertEquals("", undone.inserted)
        assertEquals("", applyTextEdit("abc", undone))
        assertFalse(history.canUndo)
    }

    @Test
    fun typingAfterPauseStartsNewStep() {
        val history = TextEditHistory(mergeWindowMs = 500)
        history.record(TextEdit(0, "", "a"), now = 0)
        history.record(TextEdit(1, "", "b"), now = 900)
        assertTrue(history.undo() != null)
        assertTrue(history.undo() != null)
        assertNull(history.undo())
    }

    @Test
    fun consecutiveBackspaceMerges() {
        val history = TextEditHistory()
        history.record(TextEdit(2, "c", ""), now = 0)
        history.record(TextEdit(1, "b", ""), now = 100)
        val undone = history.undo()!!
        assertEquals(1, undone.start)
        assertEquals("", undone.removed)
        assertEquals("bc", undone.inserted)
        assertEquals("abc", applyTextEdit("a", undone))
    }

    @Test
    fun newEditClearsRedoStack() {
        val history = TextEditHistory()
        history.record(TextEdit(0, "", "a"), now = 0)
        history.undo()
        assertTrue(history.canRedo)
        history.record(TextEdit(0, "", "b"), now = 5_000)
        assertFalse(history.canRedo)
    }

    @Test
    fun emptyEditIsIgnored() {
        val history = TextEditHistory()
        history.record(TextEdit(0, "", ""))
        assertFalse(history.canUndo)
    }

    @Test
    fun stepsAreCappedByMaxSteps() {
        val history = TextEditHistory(maxSteps = 3)
        for (i in 0 until 5) {
            history.record(TextEdit(0, "", "x"), now = 10_000L + i * 10_000)
        }
        var count = 0
        while (history.undo() != null) count++
        assertEquals(3, count)
    }

    @Test
    fun charBudgetDropsOlderStepsButKeepsLatest() {
        val history = TextEditHistory(maxSteps = 100, maxChars = 10)
        history.record(TextEdit(0, "", "aaaa"), now = 0)
        history.record(TextEdit(0, "", "bbbb"), now = 10_000)
        history.record(TextEdit(0, "", "cccc"), now = 20_000)
        var count = 0
        while (history.undo() != null) count++
        assertEquals(2, count)
    }
}
