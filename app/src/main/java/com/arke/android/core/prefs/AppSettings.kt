package com.arke.android.core.prefs


import android.content.Context

/** 预览 PDF 时用哪套阅读器。 */
enum class PdfReaderChoice(val label: String, val description: String) {
    QINGYUE("轻阅版（推荐）", "连续滚动、双指缩放、页面总览、跳页、书签、三档夜间模式"),
    ARKE_NATIVE("Arke 原生", "逐页翻页的简单预览（上一页 / 下一页）"),
}

/** 应用级设置，存在应用私有 SharedPreferences（arke_settings）。 */
class AppSettings(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("arke_settings", Context.MODE_PRIVATE)

    var pdfReader: PdfReaderChoice
        get() {
            val name = sp.getString(KEY_PDF_READER, null)
            return PdfReaderChoice.entries.firstOrNull { it.name == name } ?: PdfReaderChoice.QINGYUE
        }
        set(value) {
            sp.edit().putString(KEY_PDF_READER, value.name).apply()
        }

    /** 主题模式（ThemeMode 名称：SYSTEM / LIGHT / DARK）。 */
    var themeMode: String
        get() = sp.getString(KEY_THEME_MODE, null) ?: "SYSTEM"
        set(value) {
            sp.edit().putString(KEY_THEME_MODE, value).apply()
        }

    /** 强调色 id（orange / blue / …）；与 ui.theme.ArkeAccent 对应。 */
    var accent: String
        get() = sp.getString(KEY_ACCENT, null) ?: "orange"
        set(value) {
            sp.edit().putString(KEY_ACCENT, value).apply()
        }

    /** 编辑器是否自动换行（默认关闭，与桌面编辑习惯一致）。 */
    var editorWrapLines: Boolean
        get() = sp.getBoolean(KEY_EDITOR_WRAP, false)
        set(value) {
            sp.edit().putBoolean(KEY_EDITOR_WRAP, value).apply()
        }

    /** 最近搜索过的关键词（最新的在前，最多 20 条）。 */
    fun recentQueries(): List<String> =
        sp.getString(KEY_SEARCH_HISTORY, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** 记录一次搜索关键词；同一词去重后放到最前。 */
    fun addQuery(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val next = (listOf(text) + recentQueries().filterNot { it == text }).take(20)
        sp.edit().putString(KEY_SEARCH_HISTORY, next.joinToString("\n")).apply()
    }

    fun clearQueries() {
        sp.edit().remove(KEY_SEARCH_HISTORY).apply()
    }

    companion object {
        private const val KEY_PDF_READER = "pdf_reader"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT = "accent"
        private const val KEY_EDITOR_WRAP = "editor_wrap_lines"
    }
}
