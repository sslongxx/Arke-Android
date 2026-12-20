package com.arke.android.core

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

    companion object {
        private const val KEY_PDF_READER = "pdf_reader"
    }
}
