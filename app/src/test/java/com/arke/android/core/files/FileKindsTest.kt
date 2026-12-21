package com.arke.android.core.files

import org.junit.Assert.assertEquals
import org.junit.Test

class FileKindsTest {
    @Test
    fun exposesCodeAndConfigFilesAsText() {
        for (name in listOf("Main.kt", "app.rs", "index.ts", "config.json", "notes.md", "run.sh", "style.css", "Makefile", "hosts", ".env")) {
            assertEquals(name, FileKind.TEXT, fileKindOf(name))
        }
    }

    @Test
    fun keepsOtherKindsUnchanged() {
        assertEquals(FileKind.ARCHIVE, fileKindOf("a.zip"))
        assertEquals(FileKind.PDF, fileKindOf("a.pdf"))
        assertEquals(FileKind.IMAGE, fileKindOf("a.png"))
        assertEquals(FileKind.VIDEO, fileKindOf("a.mp4"))
    }

    @Test
    fun leavesBinaryExtensionsUnknown() {
        for (name in listOf("app.apk", "game.obb", "data.bin", "image.psd")) {
            assertEquals(name, FileKind.UNKNOWN, fileKindOf(name))
        }
    }
}
