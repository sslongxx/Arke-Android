package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {
    @Test
    fun splitsQueryOnWhitespace() {
        assertEquals(listOf("report", "ext:pdf"), queryTokens("  report   ext:pdf  "))
        assertTrue(queryTokens("   ").isEmpty())
    }

    @Test
    fun matchesConditionTokenExactlyAndCaseInsensitively() {
        assertTrue(hasQueryToken("a TYPE:image b", "type:image"))
        assertFalse(hasQueryToken("type:imagefoo", "type:image"))
        assertFalse(hasQueryToken("", "type:image"))
    }

    @Test
    fun detectsContentTerm() {
        assertTrue(hasContentTerm("notes Content:budget"))
        assertTrue(hasContentTerm("content:"))
        assertFalse(hasContentTerm("notes type:image"))
        assertFalse(hasContentTerm(""))
    }
}
