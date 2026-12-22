package com.arke.android.core.files

import java.util.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipCompressionTest {

    @Test
    fun detectsPrecompressedExtensions() {
        assertTrue(ZipCompression.isPrecompressed("photo.JPG"))
        assertTrue(ZipCompression.isPrecompressed("movie.mp4"))
        assertTrue(ZipCompression.isPrecompressed("report.docx"))
        assertTrue(ZipCompression.isPrecompressed("backup.tar.zip"))
        assertFalse(ZipCompression.isPrecompressed("notes.txt"))
        assertFalse(ZipCompression.isPrecompressed("paper.pdf"))
        assertFalse(ZipCompression.isPrecompressed("README"))
        assertFalse(ZipCompression.isPrecompressed("trailing."))
    }

    @Test
    fun deflatesCompressibleTextButNotRandomData() {
        val text = "the quick brown fox jumps over the lazy dog\n".repeat(1500).toByteArray()
        assertTrue(ZipCompression.worthDeflating(text))

        val random = ByteArray(ZipCompression.SAMPLE_BYTES).also { Random(7).nextBytes(it) }
        assertFalse(ZipCompression.worthDeflating(random))

        assertTrue(ZipCompression.worthDeflating(ByteArray(0)))
        assertTrue(ZipCompression.worthDeflating("hello hello hello".toByteArray()))
    }
}
