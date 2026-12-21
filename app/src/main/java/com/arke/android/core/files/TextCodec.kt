package com.arke.android.core.files

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * 编辑文本时可选的保存编码。
 * `defaultBom` 是用户在菜单里直接选它时默认带不带 BOM（自动识别出的 UTF-16 无 BOM 会单独记 `bom = false`）。
 */
enum class TextEncoding(val label: String, val charsetName: String, val defaultBom: Boolean) {
    UTF_8("UTF-8", "UTF-8", false),
    UTF_8_BOM("UTF-8（BOM）", "UTF-8", true),
    GB18030("GB18030", "GB18030", false),
    UTF_16_LE("UTF-16 LE", "UTF-16LE", true),
    UTF_16_BE("UTF-16 BE", "UTF-16BE", true),
    ;

    val charset: Charset get() = Charset.forName(charsetName)
}

/** 文本解码结果：正常文本（带识别出的编码）或看起来是二进制。 */
sealed interface TextDecode {
    data class Ok(val text: String, val encoding: TextEncoding, val bom: Boolean) : TextDecode
    data object Binary : TextDecode
}

/**
 * 编辑器用的文本编解码。
 * 识别顺序：BOM → 无 BOM 的 UTF-16（按零字节位置猜）→ 二进制检查 → 严格 UTF-8 → GB18030（GBK 超集）。
 * 预览页的编码识别走 Rust 内核；编辑需要能原样写回，所以这里用 JVM 字符集做严格解码。
 */
object TextCodec {
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

    fun detect(bytes: ByteArray): TextDecode {
        if (bytes.isEmpty()) return TextDecode.Ok("", TextEncoding.UTF_8, bom = false)
        if (startsWith(bytes, UTF8_BOM)) {
            return decodeAfter(bytes, UTF8_BOM.size, TextEncoding.UTF_8_BOM, bom = true)
        }
        if (startsWith(bytes, UTF16LE_BOM)) {
            return decodeAfter(bytes, UTF16LE_BOM.size, TextEncoding.UTF_16_LE, bom = true)
        }
        if (startsWith(bytes, UTF16BE_BOM)) {
            return decodeAfter(bytes, UTF16BE_BOM.size, TextEncoding.UTF_16_BE, bom = true)
        }
        guessUtf16(bytes)?.let { encoding ->
            return decodeAfter(bytes, 0, encoding, bom = false)
        }
        if (looksBinary(bytes)) return TextDecode.Binary
        decodeStrict(bytes, 0, StandardCharsets.UTF_8)?.let {
            return TextDecode.Ok(it, TextEncoding.UTF_8, bom = false)
        }
        val gb = runCatching { TextEncoding.GB18030.charset }.getOrNull()
        if (gb != null) {
            decodeStrict(bytes, 0, gb)?.let { return TextDecode.Ok(it, TextEncoding.GB18030, bom = false) }
        }
        return TextDecode.Binary
    }

    /** 按选定编码与 BOM 设置编码文本。GB18030 没有 BOM 约定，`bom` 会被忽略。 */
    fun encode(text: String, encoding: TextEncoding, bom: Boolean): ByteArray {
        val body = text.toByteArray(encoding.charset)
        if (!bom) return body
        val prefix = when (encoding) {
            TextEncoding.UTF_8, TextEncoding.UTF_8_BOM -> UTF8_BOM
            TextEncoding.UTF_16_LE -> UTF16LE_BOM
            TextEncoding.UTF_16_BE -> UTF16BE_BOM
            TextEncoding.GB18030 -> return body
        }
        return prefix + body
    }

    private fun decodeAfter(bytes: ByteArray, offset: Int, encoding: TextEncoding, bom: Boolean): TextDecode {
        val text = decodeStrict(bytes, offset, encoding.charset) ?: return TextDecode.Binary
        return TextDecode.Ok(text, encoding, bom)
    }

    private fun decodeStrict(bytes: ByteArray, offset: Int, charset: Charset): String? = runCatching {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
            .toString()
    }.getOrNull()

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) if (bytes[i] != prefix[i]) return false
        return true
    }

    /** 无 BOM 的 UTF-16：ASCII 字符的高位字节是 0，且总落在同一侧。 */
    private fun guessUtf16(bytes: ByteArray): TextEncoding? {
        val sample = minOf(bytes.size, 4096) and 1.inv()
        if (sample < 8) return null
        var evenZero = 0
        var oddZero = 0
        var i = 0
        while (i < sample) {
            if (bytes[i].toInt() == 0) evenZero++
            if (bytes[i + 1].toInt() == 0) oddZero++
            i += 2
        }
        val pairs = sample / 2
        return when {
            oddZero * 10 > pairs * 3 && evenZero * 20 < pairs -> TextEncoding.UTF_16_LE
            evenZero * 10 > pairs * 3 && oddZero * 20 < pairs -> TextEncoding.UTF_16_BE
            else -> null
        }
    }

    /** 含 NUL 或控制字符超过约 5%：当成二进制，不往编辑器里送。 */
    private fun looksBinary(bytes: ByteArray): Boolean {
        val sample = minOf(bytes.size, 8192)
        var suspicious = 0
        for (i in 0 until sample) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true
            if (b == 0x1B) continue
            if (b < 0x09 || (b in 0x0E..0x1F)) suspicious++
        }
        return suspicious * 20 > sample
    }
}
