package com.arke.android.ui.preview.pdf

import android.content.Context

/**
 * 轻阅版 PDF 阅读器的本机偏好：夜间档位、常亮、每份文档的页码/倍率/书签。
 * 全部只存在应用私有 SharedPreferences，不联网、不写外部存储。
 */
class QingYuePdfPrefs(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("qingyue_pdf", Context.MODE_PRIVATE)

    /** 0 日间 / 1 智能反色 / 2 暗色。 */
    fun nightMode(): Int = sp.getInt("night_mode", NIGHT_OFF)

    fun setNightMode(mode: Int) {
        sp.edit().putInt("night_mode", mode).apply()
    }

    fun keepScreenOn(): Boolean = sp.getBoolean("keep_screen_on", false)

    fun setKeepScreenOn(on: Boolean) {
        sp.edit().putBoolean("keep_screen_on", on).apply()
    }

    fun lastPage(key: String): Int = sp.getInt("page:$key", 0)

    fun setLastPage(key: String, page: Int) {
        sp.edit().putInt("page:$key", page).apply()
    }

    fun zoom(key: String): Float = sp.getFloat("zoom:$key", 0f)

    fun setZoom(key: String, zoom: Float) {
        sp.edit().putFloat("zoom:$key", zoom).apply()
    }

    fun bookmarks(key: String): MutableList<PdfMark> =
        PdfBookmarks.decode(sp.getString("marks:$key", "")).toMutableList()

    fun setBookmarks(key: String, marks: List<PdfMark>) {
        sp.edit().putString("marks:$key", PdfBookmarks.encode(marks)).apply()
    }

    companion object {
        const val NIGHT_OFF = 0
        const val NIGHT_INVERT = 1
        const val NIGHT_DIM = 2
    }
}
