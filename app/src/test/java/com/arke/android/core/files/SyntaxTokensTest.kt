package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyntaxTokensTest {
    @Test
    fun parsesFlatTriplets() {
        val raw = intArrayOf(0, 2, 3, 4, 9, 1, 5, 5, 2)
        assertEquals(
            listOf(
                SyntaxSpan(0, 2, SyntaxKind.KEYWORD),
                SyntaxSpan(4, 9, SyntaxKind.STRING),
            ),
            parseSyntaxSpans(raw, length = 10),
        )
    }

    @Test
    fun clampsOutOfBoundsAndSkipsUnknownKind() {
        val raw = intArrayOf(-3, 99, 0, 0, 2, 9, 1, 1, 1)
        assertEquals(
            listOf(SyntaxSpan(0, 5, SyntaxKind.COMMENT)),
            parseSyntaxSpans(raw, length = 5),
        )
    }

    @Test
    fun handlesEmptyInputs() {
        assertTrue(parseSyntaxSpans(IntArray(0), 10).isEmpty())
        assertTrue(parseSyntaxSpans(intArrayOf(0, 2, 1), 0).isEmpty())
        assertTrue(parseSyntaxSpans(intArrayOf(0, 2), 10).isEmpty())
    }
}
