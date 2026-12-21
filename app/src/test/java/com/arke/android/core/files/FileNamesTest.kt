package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {
    @Test
    fun stripsKnownArchiveSuffixes() {
        assertEquals("photos", FileNames.archiveFolderName("photos.zip"))
        assertEquals("backup", FileNames.archiveFolderName("backup.tar.gz"))
        assertEquals("logs", FileNames.archiveFolderName("logs.tar.xz"))
        assertEquals("src", FileNames.archiveFolderName("src.tar.bz2"))
        assertEquals("db", FileNames.archiveFolderName("db.tar.zst"))
        assertEquals("app", FileNames.archiveFolderName("app.7z"))
        assertEquals("pack", FileNames.archiveFolderName("pack.rar"))
        assertEquals("old", FileNames.archiveFolderName("old.tar"))
        assertEquals("pkg", FileNames.archiveFolderName("pkg.tgz"))
    }

    @Test
    fun suffixMatchIsCaseInsensitive() {
        assertEquals("archive", FileNames.archiveFolderName("archive.ZIP"))
        assertEquals("data", FileNames.archiveFolderName("data.Tar.GZ"))
    }

    @Test
    fun keepsDotsInsideTheStem() {
        assertEquals("name.backup", FileNames.archiveFolderName("name.backup.unknown"))
        assertEquals("a.b", FileNames.archiveFolderName("a.b.c"))
        assertEquals("plain", FileNames.archiveFolderName("plain"))
    }

    @Test
    fun blankStemFallsBackToDefault() {
        assertEquals("解压结果", FileNames.archiveFolderName(".zip"))
        assertEquals("解压结果", FileNames.archiveFolderName("...rar"))
    }
}
