package com.arke.android.core.storage

import com.arke.android.core.files.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NodeIoTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun validateFileNameRejectsInvalidNames() {
        assertNull(NodeIo.validateFileName("photo.jpg"))
        assertNull(NodeIo.validateFileName("  带空格  "))
        assertNotNull(NodeIo.validateFileName(""))
        assertNotNull(NodeIo.validateFileName("   "))
        assertNotNull(NodeIo.validateFileName("."))
        assertNotNull(NodeIo.validateFileName(".."))
        assertNotNull(NodeIo.validateFileName("dir/name"))
    }

    @Test
    fun uniqueNameAppendsNumberBeforeExtension() {
        val dir = temp.newFolder("root")
        File(dir, "a.jpg").createNewFile()
        File(dir, "a (1).jpg").createNewFile()
        val parent = LocalNode(dir)
        assertEquals("a (2).jpg", NodeIo.uniqueName(parent, "a.jpg"))
        assertEquals("b.txt", NodeIo.uniqueName(parent, "b.txt"))
    }

    @Test
    fun uniqueNameHandlesNamesWithoutExtension() {
        val dir = temp.newFolder("noext")
        File(dir, "README").createNewFile()
        val parent = LocalNode(dir)
        assertEquals("README (1)", NodeIo.uniqueName(parent, "README"))
    }
}
