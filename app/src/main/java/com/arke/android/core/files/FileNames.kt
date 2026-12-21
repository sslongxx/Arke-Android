package com.arke.android.core.files

/** 文件名与压缩包命名相关的小工具（纯函数，便于单元测试）。 */
object FileNames {
    private val ARCHIVE_SUFFIXES = listOf(
        ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".tbz",
        ".txz", ".tzst", ".zip", ".7z", ".rar", ".tar",
    )

    private val BYTE_SPLIT_SUFFIX = Regex("""\.\d{3}$""")
    private val RAR_PART = Regex("""^(.*)\.part\d+\.rar$""", RegexOption.IGNORE_CASE)

    /**
     * 解压文件夹默认名：去掉压缩扩展名与分卷编号（`x.zip.001`、`x.part1.rar` 都取 `x`）；
     * 没有名字时退回「解压结果」。
     */
    fun archiveFolderName(fileName: String): String {
        var name = fileName
        if (BYTE_SPLIT_SUFFIX.containsMatchIn(name)) {
            val stripped = name.replace(BYTE_SPLIT_SUFFIX, "")
            if (ARCHIVE_SUFFIXES.any { stripped.lowercase().endsWith(it) }) name = stripped
        }
        RAR_PART.matchEntire(name)?.let { match ->
            return match.groupValues[1].trim('.', ' ').ifBlank { "解压结果" }
        }
        val lower = name.lowercase()
        val cut = ARCHIVE_SUFFIXES.firstOrNull { lower.endsWith(it) }
        val stem = if (cut != null) name.dropLast(cut.length) else name.substringBeforeLast('.', name)
        return stem.trim('.', ' ').ifBlank { "解压结果" }
    }

    /** 桌面快捷方式短标题：折叠空白、按 Unicode 字符截断（超出用 …），空名退回「文件夹」。 */
    fun shortcutLabel(raw: String, maxLength: Int = 24): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return "文件夹"
        val limit = maxLength.coerceAtLeast(2)
        if (clean.codePointCount(0, clean.length) <= limit) return clean
        val cut = clean.substring(0, clean.offsetByCodePoints(0, limit - 1))
        return "$cut…"
    }

    /** 接收分享时的文件名清洗：只取最后一段路径、去掉控制字符，空名 / `.` / `..` 用兜底名。 */
    fun safeReceiveName(raw: String?, fallback: String): String {
        val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.filter { it >= ' ' && it != '\u007f' }.trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") fallback else cleaned
    }

    /** 没有扩展名时按 MIME 扩展名补上（用于外部 content:// 文件判断预览类型）。 */
    fun appendExtension(name: String, ext: String?): String {
        val e = ext?.trim()?.trimStart('.')?.lowercase().orEmpty()
        if (e.isEmpty() || name.contains('.')) return name
        return "$name.$e"
    }

    /** 分享来的纯文本保存成的时间戳文件名。 */
    fun sharedTextFileName(stamp: String): String = "分享文本-$stamp.txt"
}
