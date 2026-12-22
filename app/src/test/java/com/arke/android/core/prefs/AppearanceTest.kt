package com.arke.android.core.prefs

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {

    @Test
    fun uiScaleClampsToNearestStep() {
        assertEquals(UiScale.SMALL, UiScale.fromPercent(40))
        assertEquals(UiScale.SMALL, UiScale.fromPercent(88))
        assertEquals(UiScale.STANDARD, UiScale.fromPercent(100))
        assertEquals(UiScale.LARGE, UiScale.fromPercent(112))
        assertEquals(UiScale.EXTRA_LARGE, UiScale.fromPercent(200))
        assertEquals(1.15f, UiScale.LARGE.factor, 0.0001f)
    }

    @Test
    fun listDensityFallsBackToStandard() {
        assertEquals(ListDensity.COMPACT, ListDensity.byId("compact"))
        assertEquals(ListDensity.COMFORTABLE, ListDensity.byId("comfortable"))
        assertEquals(ListDensity.STANDARD, ListDensity.byId(null))
        assertEquals(ListDensity.STANDARD, ListDensity.byId("unknown"))
    }
}
