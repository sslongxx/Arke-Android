package com.arke.android.core.files

import com.arke.android.core.storage.LocalNode
import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TextFileStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun readsUpToLimitAndSignalsOverflow() {
        val file = temp.newFile("a.txt")
        file.writeBytes("0123456789".toByteArray())
        val node = LocalNode(file)
        assertArrayEquals("01234".toByteArray() + byteArrayOf('5'.code.toByte()), TextFileStore.readBytes(node, 5))
        assertEquals(6, TextFileStore.readBytes(node, 5)!!.size)
        assertArrayEquals("0123456789".toByteArray(), TextFileStore.readBytes(node, 10))
        assertArrayEquals("0123456789".toByteArray(), TextFileStore.readBytes(node, 100))
    }

    @Test
    fun returnsNullWhenUnreadable() {
        val missing = LocalNode(File(temp.root, "missing.txt"))
        assertNull(TextFileStore.readBytes(missing, 100))
    }

    @Test
    fun writesAtomicallyAndCleansTempFile() {
        val file = temp.newFile("note.md")
        file.writeText("旧内容")
        val node = LocalNode(file)
        TextFileStore.writeBytes(node, "新的内容\n".toByteArray())
        assertEquals("新的内容\n", file.readText())
        assertEquals(listOf("note.md"), temp.root.list()!!.toList())
        assertTrue(TextFileStore.isWritable(node))
    }

    @Test
    fun failsWhenParentDirectoryMissing() {
        val node = LocalNode(File(temp.root, "missing/note.md"))
        assertNotNull(assertThrows(IOException::class.java) {
            TextFileStore.writeBytes(node, "x".toByteArray())
        })
    }
}
