package com.arke.android.core.files

import java.util.zip.Deflater

/**
 * 压缩为 zip 时判断某个文件值不值得 deflate。规则与上游 Arke 一致：
 * - 已经是压缩格式的扩展名（图片、视频、音频、压缩包、Office / EPUB 等）直接不压缩；
 * - 其余文件取开头 64 KB 用最快档试压，省不到 5% 的也不压缩（写进 zip 时用 0 级 deflate，
 *   兼容性不变，但几乎不耗 CPU，也不让文件变大）。
 */
internal object ZipCompression {
    const val SAMPLE_BYTES = 64 * 1024
    private const val MIN_SAVING_PERCENT = 5

    private val PRECOMPRESSED = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif",
        "mp4", "m4v", "mkv", "mov", "avi", "webm", "wmv",
        "mp3", "aac", "m4a", "ogg", "opus", "flac", "wma",
        "zip", "7z", "rar", "gz", "tgz", "bz2", "xz", "zst", "lz4",
        "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "jar", "apk", "msix", "whl", "nupkg",
    )

    fun isPrecompressed(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot < 0 || dot == name.length - 1) return false
        return name.substring(dot + 1).lowercase() in PRECOMPRESSED
    }

    /** 用最快档试压样本，压缩后至少省 5% 才返回 true。 */
    fun worthDeflating(sample: ByteArray): Boolean {
        if (sample.isEmpty()) return true
        val deflater = Deflater(Deflater.BEST_SPEED, true)
        try {
            deflater.setInput(sample)
            deflater.finish()
            val out = ByteArray(sample.size + 1024)
            var total = 0
            while (!deflater.finished() && total < out.size) {
                val n = deflater.deflate(out, total, out.size - total)
                if (n <= 0) break
                total += n
            }
            if (!deflater.finished()) return true
            return total * 100 <= sample.size * (100 - MIN_SAVING_PERCENT)
        } finally {
            deflater.end()
        }
    }
}
