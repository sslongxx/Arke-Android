package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {
    @Test
    fun findsAllCaseSensitiveMatches() {
        val matches = TextSearch.findAll("abc ABC abc", "abc")
        assertEquals(listOf(TextMatch(0, 3), TextMatch(8, 11)), matches)
    }

    @Test
    fun findsCaseInsensitiveMatches() {
        val matches = TextSearch.findAll("abc ABC abc", "abc", caseSensitive = false)
        assertEquals(listOf(TextMatch(0, 3), TextMatch(4, 7), TextMatch(8, 11)), matches)
    }

    @Test
    fun matchesDoNotOverlap() {
        val matches = TextSearch.findAll("aaaa", "aa")
        assertEquals(listOf(TextMatch(0, 2), TextMatch(2, 4)), matches)
    }

    @Test
    fun emptyQueryOrEmptyTextYieldsNothing() {
        assertTrue(TextSearch.findAll("abc", "").isEmpty())
        assertTrue(TextSearch.findAll("", "abc").isEmpty())
        assertTrue(TextSearch.findAll("abc", "abc", limit = 0).isEmpty())
    }

    @Test
    fun limitCapsResultCount() {
        val matches = TextSearch.findAll("a a a a", "a", limit = 2)
        assertEquals(2, matches.size)
    }

    @Test
    fun replaceAllHandlesLiteralDollarAndCaseInsensitive() {
        assertEquals("x x x", TextSearch.replaceAll("\$1 \$1 \$1", "\$1", "x"))
        assertEquals("X b X", TextSearch.replaceAll("a b A", "a", "X", caseSensitive = false))
        assertEquals("abc", TextSearch.replaceAll("abc", "", "x"))
        assertEquals("abc", TextSearch.replaceAll("abc", "z", "x"))
    }

    @Test
    fun countsMatchesWithoutBuildingList() {
        assertEquals(0, TextSearch.countMatches("abc", "z"))
        assertEquals(3, TextSearch.countMatches("a A a", "a", caseSensitive = false))
        assertEquals(2, TextSearch.countMatches("aaaa", "aa"))
        assertEquals(0, TextSearch.countMatches("abc", ""))
    }
}
