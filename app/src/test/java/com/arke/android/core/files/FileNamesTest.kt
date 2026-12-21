package com.arke.android.core.files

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
    fun stripsSplitVolumeNumbers() {
        assertEquals("photos", FileNames.archiveFolderName("photos.zip.001"))
        assertEquals("data", FileNames.archiveFolderName("data.tar.gz.001"))
        assertEquals("pack", FileNames.archiveFolderName("pack.7z.001"))
        assertEquals("movie", FileNames.archiveFolderName("movie.part1.rar"))
        assertEquals("movie", FileNames.archiveFolderName("movie.PART01.RAR"))
        // 点号不是三位分卷编号时不按分卷处理
        assertEquals("report", FileNames.archiveFolderName("report.1234"))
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

    @Test
    fun shortcutLabelCollapsesWhitespaceAndTruncates() {
        assertEquals("下载", FileNames.shortcutLabel("  下载  "))
        assertEquals("a b", FileNames.shortcutLabel("a\n\tb"))
        assertEquals("文件夹", FileNames.shortcutLabel("   "))
        val long = FileNames.shortcutLabel("123456789012345678901234567890")
        assertEquals("12345678901234567890123…", long)
        assertEquals(24, long.length)
    }

    @Test
    fun shortcutLabelTruncatesByCodePoint() {
        // 不拆断 emoji 的代理对
        val label = FileNames.shortcutLabel("😀".repeat(30), maxLength = 5)
        assertEquals("😀😀😀😀…", label)
    }

    @Test
    fun safeReceiveNameKeepsOnlyLastPathSegment() {
        assertEquals("report.pdf", FileNames.safeReceiveName("report.pdf", "fallback"))
        assertEquals("passwd", FileNames.safeReceiveName("../etc/passwd", "fallback"))
        assertEquals("a.txt", FileNames.safeReceiveName("C:\\temp\\a.txt", "fallback"))
        assertEquals("badname", FileNames.safeReceiveName("\u0000bad\nname", "fallback"))
    }

    @Test
    fun safeReceiveNameFallsBackForEmptyOrDotNames() {
        assertEquals("fallback", FileNames.safeReceiveName(null, "fallback"))
        assertEquals("fallback", FileNames.safeReceiveName("   ", "fallback"))
        assertEquals("fallback", FileNames.safeReceiveName(".", "fallback"))
        assertEquals("fallback", FileNames.safeReceiveName("..", "fallback"))
    }

    @Test
    fun appendExtensionOnlyWhenMissing() {
        assertEquals("photo.jpg", FileNames.appendExtension("photo", "jpg"))
        assertEquals("photo.jpg", FileNames.appendExtension("photo", ".JPG"))
        assertEquals("photo.jpg", FileNames.appendExtension("photo.jpg", "png"))
        assertEquals("v1.2", FileNames.appendExtension("v1.2", "pdf"))
        assertEquals("README", FileNames.appendExtension("README", null))
        assertEquals("README", FileNames.appendExtension("README", " "))
    }

    @Test
    fun sharedTextFileNameUsesStamp() {
        assertEquals("分享文本-20261221-212959.txt", FileNames.sharedTextFileName("20261221-212959"))
    }
}
