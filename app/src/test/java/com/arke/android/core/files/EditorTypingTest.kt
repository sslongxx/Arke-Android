package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTypingTest {

    @Test
    fun newlineInheritsIndentAndRespectsSelection() {
        val sameLine = EditorTyping.newline("    foo", 7, 7)
        assertEquals("\n    ", sameLine.text)
        assertEquals(12, sameLine.selectionStart)

        val replaced = EditorTyping.newline("abc", 1, 2)
        assertEquals("\n", replaced.text)
        assertEquals(2, replaced.selectionStart)

        val crlf = EditorTyping.newline("a\r\nb", 3, 3)
        assertEquals("\r\n", crlf.text)
        assertEquals(5, crlf.selectionStart)
    }

    @Test
    fun newlineIndentsAfterOpenBracketAndSplitsClosingBracket() {
        val afterOpen = EditorTyping.newline("if (x) {", 8, 8)
        assertEquals("\n    ", afterOpen.text)

        val nested = EditorTyping.newline("  if (x) {", 10, 10)
        assertEquals("\n      ", nested.text)

        val split = EditorTyping.newline("if (x) {}", 8, 8)
        assertEquals("\n    \n", split.text)
        assertEquals(13, split.selectionStart)

        val replacingClose = EditorTyping.newline("if (x) {}", 8, 9)
        assertEquals("\n    ", replacingClose.text)
    }

    @Test
    fun pairsBracketsAndQuotes() {
        val open = EditorTyping.onChar("", 0, 0, '(')
        assertTrue(open is EditorTyping.TypingAction.Replace)
        val openEdit = (open as EditorTyping.TypingAction.Replace).edit
        assertEquals("()", openEdit.text)
        assertEquals(1, openEdit.selectionStart)
        assertEquals(1, openEdit.selectionEnd)

        val beforeClose = EditorTyping.onChar("}", 0, 0, '{')
        val beforeCloseEdit = (beforeClose as EditorTyping.TypingAction.Replace).edit
        assertEquals("{", beforeCloseEdit.text)
        assertEquals(1, beforeCloseEdit.selectionStart)

        val wrap = EditorTyping.onChar("abc", 0, 3, '[')
        val wrapEdit = (wrap as EditorTyping.TypingAction.Replace).edit
        assertEquals("[abc]", wrapEdit.text)
        assertEquals(1, wrapEdit.selectionStart)
        assertEquals(4, wrapEdit.selectionEnd)

        val quote = EditorTyping.onChar("say ", 4, 4, '"')
        assertTrue(quote is EditorTyping.TypingAction.Replace)
        val apostrophe = EditorTyping.onChar("don", 3, 3, '\'')
        assertTrue(apostrophe is EditorTyping.TypingAction.Ignore)
        val insideWord = EditorTyping.onChar("a b", 1, 1, '"')
        assertTrue(insideWord is EditorTyping.TypingAction.Ignore)
    }

    @Test
    fun skipsClosingBracketAndExistingQuote() {
        assertTrue(EditorTyping.onChar("()", 1, 1, ')') is EditorTyping.TypingAction.MoveOver)
        assertTrue(EditorTyping.onChar("\"\"", 1, 1, '"') is EditorTyping.TypingAction.MoveOver)
        assertTrue(EditorTyping.onChar("abc", 1, 1, ')') is EditorTyping.TypingAction.Ignore)
        assertFalse(EditorTyping.shouldPairQuote("a", 1, '"'))
    }

    @Test
    fun tabInsertsIndentAndIndentsSelectedLines() {
        val single = EditorTyping.indent("ab", 1, 1)
        assertEquals("    ", single.text)
        assertEquals(5, single.selectionStart)

        val all = EditorTyping.indent("a\nb", 0, 3)
        assertEquals("    a\n    b", all.text)
        assertEquals(0, all.selectionStart)
        assertEquals(11, all.selectionEnd)

        val middle = EditorTyping.indent("abc\ndef", 1, 5)
        assertEquals("    abc\n    def", middle.text)
        assertEquals(5, middle.selectionStart)
        assertEquals(13, middle.selectionEnd)

        val trailing = EditorTyping.indent("a\n", 0, 2)
        assertEquals("    a\n", trailing.text)
        assertEquals("    a\n".length, trailing.selectionEnd)
    }
}
