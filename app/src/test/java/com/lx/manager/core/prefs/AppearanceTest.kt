package com.lx.manager.core.prefs

import com.lx.manager.ui.theme.ThemeMode
import com.lx.manager.ui.theme.prefersDark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun toolbarActionsDefaultParseAndCap() {
        assertEquals(
            listOf(ToolbarAction.SEARCH, ToolbarAction.PLACES, ToolbarAction.HOME, ToolbarAction.REFRESH),
            ToolbarAction.parse(null),
        )
        assertEquals(emptyList<ToolbarAction>(), ToolbarAction.parse(""))
        assertEquals(
            listOf(ToolbarAction.SORT, ToolbarAction.TASKS),
            ToolbarAction.parse("unknown, sort ,tasks,sort"),
        )
        // 超过上限时截取前 4 个
        val many = ToolbarAction.entries.joinToString(",") { it.id }
        assertEquals(4, ToolbarAction.parse(many).size)
        assertEquals("search,places", ToolbarAction.serialize(listOf(ToolbarAction.SEARCH, ToolbarAction.PLACES)))
    }

    @Test
    fun grayThemeAndWallpaperScrim() {
        assertEquals("深灰", ThemeMode.GRAY.label)
        assertTrue(ThemeMode.GRAY.prefersDark(false))
        assertTrue(ThemeMode.DARK.prefersDark(false))
        assertFalse(ThemeMode.LIGHT.prefersDark(true))
        assertTrue(ThemeMode.SYSTEM.prefersDark(true))
        assertEquals(WallpaperScrim.default, WallpaperScrim.byId(null))
        assertEquals(WallpaperScrim.MEDIUM, WallpaperScrim.byId("unknown"))
        assertEquals(WallpaperScrim.SOFT, WallpaperScrim.byId("soft"))
        assertTrue(WallpaperScrim.CLEAR.alpha < WallpaperScrim.MEDIUM.alpha)
        assertTrue(WallpaperScrim.MEDIUM.alpha < WallpaperScrim.SOFT.alpha)
    }
}
