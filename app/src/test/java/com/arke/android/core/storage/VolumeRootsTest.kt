package com.arke.android.core.storage

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeRootsTest {
    private val primary = File("/storage/emulated/0")
    private val sd = File("/storage/1A2B-3C4D")
    private val appHome = File("/storage/emulated/0/Android/data/com.arke.android/files/Arke")

    private fun roots() = localVolumeRoots(primary, listOf("SD 卡" to sd), appHome)

    @Test
    fun rootsKeepPrimaryRemovableAndAppHomeOrder() {
        val roots = roots()
        assertEquals(listOf("内部存储", "SD 卡", "应用专属目录"), roots.map { it.label })
        assertEquals(listOf(primary, sd, appHome), roots.map { it.dir })
    }

    @Test
    fun displayLocationReplacesKnownRootPrefix() {
        val roots = roots()
        assertEquals("内部存储", displayLocation(primary.absolutePath, roots))
        assertEquals("内部存储/DCIM/Camera", displayLocation("${primary.absolutePath}/DCIM/Camera", roots))
        assertEquals("SD 卡/Download", displayLocation("${sd.absolutePath}/Download", roots))
        // 前缀相似但不在同一目录下：不匹配
        assertEquals("/storage/emulated/01/DCIM", displayLocation("/storage/emulated/01/DCIM", roots))
        assertEquals("/mnt/unknown/x", displayLocation("/mnt/unknown/x", roots))
    }

    @Test
    fun longestRootWinsWhenRootsNest() {
        val nested = localVolumeRoots(primary, listOf("SD 卡" to sd), appHome)
        val match = matchVolumeRoot("${appHome.absolutePath}/samples/a.md", nested)
        assertNotNull(match)
        assertEquals("应用专属目录", match!!.label)
        assertEquals("应用专属目录", displayLocation("${appHome.absolutePath}/samples/a.md", nested).substringBefore('/'))
    }

    @Test
    fun chainToLocalBuildsCumulativeStackFromRoot() {
        val target = Place.Folder(LocalNode(File("${primary.absolutePath}/DCIM/Camera")), title = "我的相机")
        val chain = chainToLocal(target, roots())
        assertNotNull(chain)
        assertEquals(listOf("内部存储", "DCIM", "我的相机"), chain!!.map { it.displayName })
        assertEquals(
            listOf(primary.absolutePath, "${primary.absolutePath}/DCIM", "${primary.absolutePath}/DCIM/Camera"),
            chain.map { (it.node as LocalNode).file.absolutePath },
        )
    }

    @Test
    fun chainToLocalOnRootReturnsSingleEntry() {
        val chain = chainToLocal(Place.Folder(LocalNode(sd)), roots())
        assertEquals(listOf("SD 卡"), chain!!.map { it.displayName })
        assertNull(chainToLocal(Place.Folder(LocalNode(File("/mnt/other"))), roots()))
    }

    @Test
    fun resolveLocalPathInputHandlesAbsoluteVolumeAndRelativePaths() {
        val tmp = Files.createTempDirectory("arke-roots").toFile()
        try {
            val root = File(tmp, "internal").apply { mkdirs() }
            val dcim = File(root, "DCIM/Camera").apply { mkdirs() }
            val music = File(root, "Music").apply { mkdirs() }
            val card = File(tmp, "card").apply { mkdirs() }
            val roots = localVolumeRoots(root, listOf("SD 卡" to card), File(root, "Arke"))

            assertEquals(music, resolveLocalPathInput("内部存储/Music", roots, null))
            assertEquals(dcim, resolveLocalPathInput("内部存储/DCIM/Camera", roots, null))
            assertEquals(music, resolveLocalPathInput("内部存储/DCIM/../Music", roots, null))
            assertEquals(card, resolveLocalPathInput("SD 卡", roots, null))
            assertNull(resolveLocalPathInput("SD 卡/NotThere", roots, null))
            assertEquals(dcim, resolveLocalPathInput("内部存储/DCIM/./Camera", roots, null))

            // 绝对路径
            assertEquals(music, resolveLocalPathInput(music.absolutePath, roots, null))
            assertNull(resolveLocalPathInput("${tmp.absolutePath}/missing", roots, null))

            // 相对当前目录
            assertEquals(dcim, resolveLocalPathInput("Camera", roots, File(root, "DCIM")))
            assertEquals(music, resolveLocalPathInput("../Music", roots, File(root, "DCIM")))
            assertNull(resolveLocalPathInput("Camera", roots, null))
            assertTrue(resolveLocalPathInput("   ", roots, root) == null)
        } finally {
            tmp.deleteRecursively()
        }
    }
}
