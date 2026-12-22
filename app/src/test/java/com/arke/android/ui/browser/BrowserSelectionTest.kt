package com.arke.android.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserSelectionTest {

    private val keys = listOf("a", "b", "c", "d", "e")

    @Test
    fun rangeSelectsFromAnchorForwardAndBackward() {
        assertEquals(setOf("b", "c", "d"), rangeSelectKeys(keys, "b", "d"))
        assertEquals(setOf("b", "c", "d"), rangeSelectKeys(keys, "d", "b"))
        assertEquals(setOf("c"), rangeSelectKeys(keys, "c", "c"))
    }

    @Test
    fun missingAnchorFallsBackToTarget() {
        assertEquals(setOf("d"), rangeSelectKeys(keys, null, "d"))
        assertEquals(setOf("d"), rangeSelectKeys(keys, "gone", "d"))
    }

    @Test
    fun missingTargetSelectsNothing() {
        assertEquals(emptySet<String>(), rangeSelectKeys(keys, "a", "gone"))
    }
}
