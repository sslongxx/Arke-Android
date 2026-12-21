package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

/** 文件名与压缩包命名相关的小工具（纯函数，便于单元测试）。 */
object FileNames {
    private val ARCHIVE_SUFFIXES = listOf(
        ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".tbz",
        ".txz", ".tzst", ".zip", ".7z", ".rar", ".tar",
    )

    /** 解压文件夹默认名：去掉压缩扩展名；没有名字时退回「解压结果」。 */
    fun archiveFolderName(fileName: String): String {
        val lower = fileName.lowercase()
        val cut = ARCHIVE_SUFFIXES.firstOrNull { lower.endsWith(it) }
        val stem = if (cut != null) fileName.dropLast(cut.length) else fileName.substringBeforeLast('.', fileName)
        return stem.trim('.', ' ').ifBlank { "解压结果" }
    }
}
