package com.arke.android.core.files

import java.nio.charset.Charset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCodecTest {
    @Test
    fun detectsPlainUtf8() {
        val result = TextCodec.detect("你好，Arke\n".toByteArray(Charsets.UTF_8))
        assertEquals(TextDecode.Ok("你好，Arke\n", TextEncoding.UTF_8, bom = false), result)
    }

    @Test
    fun detectsAndStripsUtf8Bom() {
        val body = "hello".toByteArray(Charsets.UTF_8)
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + body
        val result = TextCodec.detect(bytes)
        assertEquals(TextDecode.Ok("hello", TextEncoding.UTF_8_BOM, bom = true), result)
        assertArrayEquals(bytes, TextCodec.encode("hello", TextEncoding.UTF_8_BOM, bom = true))
        assertArrayEquals(body, TextCodec.encode("hello", TextEncoding.UTF_8, bom = false))
    }

    @Test
    fun roundTripsUtf16WithBom() {
        val text = "hi 你好"
        for (encoding in listOf(TextEncoding.UTF_16_LE, TextEncoding.UTF_16_BE)) {
            val bytes = TextCodec.encode(text, encoding, bom = true)
            val expectedBom = if (encoding == TextEncoding.UTF_16_LE) 0xFF.toByte() else 0xFE.toByte()
            assertEquals(expectedBom, bytes[0])
            val result = TextCodec.detect(bytes)
            assertEquals(TextDecode.Ok(text, encoding, bom = true), result)
            assertArrayEquals(bytes, TextCodec.encode(text, encoding, bom = true))
        }
    }

    @Test
    fun guessesUtf16WithoutBom() {
        val le = "Hello".flatMap { listOf(it.code.toByte(), 0) }.toByteArray()
        assertEquals(TextDecode.Ok("Hello", TextEncoding.UTF_16_LE, bom = false), TextCodec.detect(le))
        val be = "Hello".flatMap { listOf(0, it.code.toByte()) }.toByteArray()
        assertEquals(TextDecode.Ok("Hello", TextEncoding.UTF_16_BE, bom = false), TextCodec.detect(be))
        // 无 BOM 的 UTF-16 保存时仍不加 BOM
        assertArrayEquals(le, TextCodec.encode("Hello", TextEncoding.UTF_16_LE, bom = false))
    }

    @Test
    fun detectsGb18030() {
        val text = "中文测试，GBK 兼容"
        val bytes = text.toByteArray(Charset.forName("GB18030"))
        assertEquals(TextDecode.Ok(text, TextEncoding.GB18030, bom = false), TextCodec.detect(bytes))
        assertArrayEquals(bytes, TextCodec.encode(text, TextEncoding.GB18030, bom = false))
        // GB18030 没有 BOM 约定：即使 bom = true 也不加前缀
        assertArrayEquals(bytes, TextCodec.encode(text, TextEncoding.GB18030, bom = true))
    }

    @Test
    fun rejectsBinaryContent() {
        assertEquals(TextDecode.Binary, TextCodec.detect(byteArrayOf(0, 1, 2, 3)))
        val pngHead = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0)
        assertEquals(TextDecode.Binary, TextCodec.detect(pngHead))
        assertEquals(TextDecode.Binary, TextCodec.detect(ByteArray(64) { 0x01 }))
        // 既不是 UTF-8 也不是 GB18030
        assertEquals(TextDecode.Binary, TextCodec.detect(ByteArray(64) { 0xFF.toByte() }))
    }

    @Test
    fun handlesEmptyAndSmallInputs() {
        assertEquals(TextDecode.Ok("", TextEncoding.UTF_8, bom = false), TextCodec.detect(ByteArray(0)))
        assertEquals(TextDecode.Ok("A", TextEncoding.UTF_8, bom = false), TextCodec.detect(byteArrayOf('A'.code.toByte())))
        assertTrue(TextCodec.encode("", TextEncoding.UTF_8, bom = false).isEmpty())
    }
}
