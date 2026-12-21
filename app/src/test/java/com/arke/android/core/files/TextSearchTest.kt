package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    @Test
    fun regexFindsMatchesAndReportsInvalidPattern() {
        val result = TextSearch.find("ab12 cd34", "\\d+", regex = true)
        assertNull(result.error)
        assertEquals(listOf(TextMatch(2, 4), TextMatch(7, 9)), result.matches)

        val insensitive = TextSearch.find("ABC abc", "abc", caseSensitive = false, regex = true)
        assertEquals(2, insensitive.matches.size)

        val invalid = TextSearch.find("abc", "(", regex = true)
        assertTrue(invalid.matches.isEmpty())
        assertNotNull(invalid.error)
    }

    @Test
    fun regexHandlesZeroLengthAndLimit() {
        val start = TextSearch.find("abc", "^", regex = true)
        assertNull(start.error)
        assertEquals(listOf(TextMatch(0, 0)), start.matches)

        val limited = TextSearch.find("a1 a2 a3", "\\d", regex = true, limit = 2)
        assertEquals(2, limited.matches.size)
        assertEquals(0, TextSearch.find("abc", "", regex = true).matches.size)
    }

    @Test
    fun regexReplaceSupportsGroupsAndReportsBadReplacement() {
        val swapped = TextSearch.replace(
            "2026-12-22", "(\\d+)-(\\d+)-(\\d+)", "\$3/\$2/\$1", regex = true,
        )
        assertNull(swapped.error)
        assertEquals("22/12/2026", swapped.text)
        assertEquals(1, swapped.count)

        val bad = TextSearch.replace("a1", "([a-z])(\\d)", "\$3", regex = true)
        assertNotNull(bad.error)
        assertEquals("a1", bad.text)

        val invalidPattern = TextSearch.replace("abc", "[", "x", regex = true)
        assertNotNull(invalidPattern.error)
        assertEquals("abc", invalidPattern.text)
    }

    @Test
    fun expandsSingleRegexReplacement() {
        val text = "a1 b2"
        val match = TextSearch.find(text, "([a-z])(\\d)", regex = true).matches[0]
        val expanded = TextSearch.expandReplacement(text, match, "([a-z])(\\d)", "\$2-\$1")
        assertNull(expanded.error)
        assertEquals("1-a", expanded.text)

        val stale = TextSearch.expandReplacement(text, TextMatch(0, 0), "([a-z])(\\d)", "\$1")
        assertNotNull(stale.error)
    }
}
