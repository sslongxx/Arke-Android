package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FixedNameRule(private val name: String) : RenameRule {
    override fun newName(original: String, index: Int): String = name
}

class BatchRenameTest {
    private fun entry(name: String) = Entry(
        node = LocalNode(File("/tmp/arke-batch-test/$name")),
        name = name,
        isDirectory = false,
        sizeBytes = null,
        modifiedAt = null,
    )

    @Test
    fun numberedRulePadsAndKeepsExtension() {
        val rule = RenameRule.Numbered(prefix = "旅行_", start = 1, digits = 3, keepExtension = true)
        assertEquals("旅行_001.jpg", rule.newName("a.jpg", 0))
        assertEquals("旅行_012.png", rule.newName("b.png", 11))
        assertEquals("旅行_001", rule.newName("README", 0))
    }

    @Test
    fun numberedRuleCanDropExtension() {
        val rule = RenameRule.Numbered(prefix = "x", start = 1, digits = 1, keepExtension = false)
        assertEquals("x1", rule.newName("photo.jpg", 0))
        assertEquals("x2", rule.newName("photo.jpg", 1))
    }

    @Test
    fun replaceRuleOnlyTouchesStem() {
        val rule = RenameRule.Replace(find = "IMG", replacement = "照片")
        assertEquals("照片_1234.jpg", rule.newName("IMG_1234.jpg", 0))
        assertEquals("keep.jpg", rule.newName("keep.jpg", 0))
        assertEquals("a.jpg", RenameRule.Replace("", "x").newName("a.jpg", 0))
    }

    @Test
    fun planAvoidsNamesHeldByUnchangedEntries() {
        // a.jpg → b.jpg 撞上不会改名的 b.jpg，自动变成 "b (1).jpg"
        val plan = planBatchRename(
            entries = listOf(entry("a.jpg"), entry("b.jpg")),
            rule = RenameRule.Replace(find = "a", replacement = "b"),
            reservedNames = emptySet(),
        )
        assertNull(plan.error)
        assertEquals("b (1).jpg", plan.previews[0].newName)
        assertTrue(plan.previews[0].changed)
        assertEquals("b.jpg", plan.previews[1].newName)
        assertFalse(plan.previews[1].changed)
        assertEquals(1, plan.changedCount)
    }

    @Test
    fun planDeduplicatesTargetsWithinTheSameBatch() {
        val plan = planBatchRename(
            entries = listOf(entry("1.txt"), entry("2.txt")),
            rule = FixedNameRule("same.txt"),
            reservedNames = emptySet(),
        )
        assertNull(plan.error)
        assertEquals("same.txt", plan.previews[0].newName)
        assertEquals("same (1).txt", plan.previews[1].newName)
    }

    @Test
    fun planRespectsReservedNames() {
        val plan = planBatchRename(
            entries = listOf(entry("a.jpg")),
            rule = RenameRule.Replace("a", "photo"),
            reservedNames = setOf("photo.jpg"),
        )
        assertNull(plan.error)
        assertEquals("photo (1).jpg", plan.previews[0].newName)
    }

    @Test
    fun planReportsInvalidNames() {
        val plan = planBatchRename(listOf(entry("a.txt")), FixedNameRule("bad/name.txt"), emptySet())
        assertNotNull(plan.error)
        assertTrue(plan.error!!.contains("不能包含 /"))
    }

    @Test
    fun planRejectsEmptySelection() {
        val plan = planBatchRename(emptyList(), RenameRule.Replace("a", "b"), emptySet())
        assertEquals("没有选中项目", plan.error)
    }
}
