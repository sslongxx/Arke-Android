package com.arke.android.core.files

import com.arke.android.nativebridge.NativeArchiveItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveListingTest {
    private fun item(path: String, size: Long = 0, dir: Boolean = false, encrypted: Boolean = false) =
        NativeArchiveItem(path = path, size = size, isDir = dir, encrypted = encrypted)

    @Test
    fun mergesFlatPathsIntoRootChildren() {
        val items = listOf(
            item("docs/readme.txt", 12),
            item("docs/guide/intro.md", 34),
            item("top.txt", 5),
        )
        val root = archiveChildren(items, "")
        assertEquals(listOf("docs", "top.txt"), root.map { it.name })
        assertTrue(root[0].isDir)
        assertEquals("docs", root[0].path)
        assertFalse(root[1].isDir)
        assertEquals(5, root[1].size)
    }

    @Test
    fun listsOnlyDirectChildrenOfPrefix() {
        val items = listOf(
            item("docs/readme.txt", 12),
            item("docs/guide/intro.md", 34),
            item("docs2/other.txt", 1),
        )
        val docs = archiveChildren(items, "docs/")
        assertEquals(listOf("guide", "readme.txt"), docs.map { it.name })
        assertEquals("docs/guide", docs[0].path)
        assertEquals("docs/readme.txt", docs[1].path)
    }

    @Test
    fun createsImplicitDirectoryForFileOnlyPaths() {
        val items = listOf(item("a/b/c/file.bin", 99))
        val root = archiveChildren(items, "")
        assertEquals(1, root.size)
        assertEquals("a", root[0].name)
        assertTrue(root[0].isDir)
        val b = archiveChildren(items, "a/")
        assertEquals("b", b.single().name)
        val c = archiveChildren(items, "a/b/")
        assertEquals("c", c.single().name)
        val leaf = archiveChildren(items, "a/b/c/")
        assertEquals("file.bin", leaf.single().name)
        assertEquals(99, leaf.single().size)
    }

    @Test
    fun sortsDirectoriesBeforeFilesIgnoringCase() {
        val items = listOf(
            item("zeta.txt", 1),
            item("Alpha.txt", 1),
            item("beta/", dir = true),
            item("Gamma/", dir = true),
            item("alpha.txt", 1),
        )
        val root = archiveChildren(items, "")
        assertEquals(listOf("beta", "Gamma", "Alpha.txt", "alpha.txt", "zeta.txt"), root.map { it.name })
    }

    @Test
    fun carriesEncryptedFlagOnlyForFiles() {
        val items = listOf(
            item("secret.bin", 10, encrypted = true),
            item("open.bin", 20, encrypted = false),
            item("dir/secret2.bin", 30, encrypted = true),
        )
        val root = archiveChildren(items, "")
        val secret = root.first { it.name == "secret.bin" }
        val open = root.first { it.name == "open.bin" }
        val dir = root.first { it.name == "dir" }
        assertTrue(secret.encrypted)
        assertFalse(open.encrypted)
        assertFalse(dir.encrypted)
        assertEquals("dir/secret2.bin", archiveChildren(items, "dir/").single().path)
        assertTrue(archiveChildren(items, "dir/").single().encrypted)
    }

    @Test
    fun ignoresItemsOutsidePrefixAndEmptyPrefixEdge() {
        val items = listOf(item("docs/a.txt", 1), item("documents/b.txt", 1))
        val docs = archiveChildren(items, "docs/")
        assertEquals(listOf("a.txt"), docs.map { it.name })
        assertTrue(archiveChildren(items, "missing/").isEmpty())
        // 显式目录条目与文件同名时目录优先，路径保持原样
        val mixed = listOf(
            item("folder", dir = true),
            item("folder/child.txt", 2),
        )
        val root = archiveChildren(mixed, "")
        assertEquals(listOf("folder"), root.map { it.name })
        assertTrue(root.single().isDir)
        assertEquals("folder/child.txt", archiveChildren(mixed, "folder/").single().path)
    }

    @Test
    fun prefersExplicitDirectoryEntryPath() {
        val items = listOf(
            item("book/", size = 0, dir = true),
            item("book/ch1.txt", size = 10),
        )
        val root = archiveChildren(items, "")
        assertEquals("book", root.single().name)
        assertEquals("book", root.single().path)
        assertEquals("book/ch1.txt", archiveChildren(items, root.single().path.trimEnd('/') + "/").single().path)
    }
}
