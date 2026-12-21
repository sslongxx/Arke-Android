package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SortOrderTest {
    @Test
    fun defaultOrderIsNameAscending() {
        val order = SortOrder()
        assertEquals(SortColumn.NAME, order.column)
        assertTrue(order.ascending)
        assertFalse(order.mixed)
    }

    @Test
    fun togglingSameColumnFlipsDirection() {
        val order = SortOrder(column = SortColumn.NAME, ascending = true)
        assertFalse(order.toggled(SortColumn.NAME).ascending)
        assertTrue(order.toggled(SortColumn.NAME).toggled(SortColumn.NAME).ascending)
    }

    @Test
    fun switchingColumnUsesItsDefaultDirection() {
        val order = SortOrder(column = SortColumn.NAME, ascending = true)
        val bySize = order.toggled(SortColumn.SIZE)
        assertEquals(SortColumn.SIZE, bySize.column)
        assertFalse(bySize.ascending)
        val byModified = order.toggled(SortColumn.MODIFIED)
        assertEquals(SortColumn.MODIFIED, byModified.column)
        assertFalse(byModified.ascending)
        val byType = order.toggled(SortColumn.TYPE)
        assertTrue(byType.ascending)
    }
}
