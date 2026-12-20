package com.arke.android.ui.preview.pdf

/** 一条书签：页码 0 起（与阅读视图一致）。 */
data class PdfMark(val page: Int, val name: String)

/**
 * 书签的存取格式（移植自轻阅 Bookmarks）：
 * 一行一条 `页码<TAB>名称`，多条用换行分隔。
 * 任何一行损坏只丢那一行，不会让整个列表读不出来。
 */
object PdfBookmarks {
    private const val LINE = "\n"
    private const val TAB = "\t"

    /** 页码升序、同一页只留一条。 */
    fun add(marks: MutableList<PdfMark>, page: Int, name: String) {
        remove(marks, page)
        marks += PdfMark(page, name)
        marks.sortBy { it.page }
    }

    fun remove(marks: MutableList<PdfMark>, page: Int): Boolean {
        val index = marks.indexOfFirst { it.page == page }
        if (index < 0) return false
        marks.removeAt(index)
        return true
    }

    fun has(marks: List<PdfMark>, page: Int): Boolean = marks.any { it.page == page }

    fun find(marks: List<PdfMark>, page: Int): PdfMark? = marks.firstOrNull { it.page == page }

    /** 序列化。名称里的制表符和换行会被压成空格，否则会把一条拆成两条。 */
    fun encode(marks: List<PdfMark>): String {
        if (marks.isEmpty()) return ""
        val out = StringBuilder()
        for (mark in marks) {
            if (mark.page < 0) continue
            if (out.isNotEmpty()) out.append(LINE)
            out.append(mark.page).append(TAB).append(sanitize(mark.name))
        }
        return out.toString()
    }

    /** 反序列化。损坏的行直接跳过，结果按页码升序去重。 */
    fun decode(text: String?): List<PdfMark> {
        if (text.isNullOrEmpty()) return emptyList()
        val out = mutableListOf<PdfMark>()
        for (line in text.split(LINE)) {
            if (line.isEmpty()) continue
            val tab = line.indexOf(TAB)
            if (tab <= 0) continue
            val page = line.substring(0, tab).trim().toIntOrNull() ?: continue
            if (page < 0) continue
            val name = line.substring(tab + 1).trim()
            if (!has(out, page)) out += PdfMark(page, name)
        }
        out.sortBy { it.page }
        return out
    }

    private fun sanitize(name: String): String {
        val s = name.replace(TAB, " ").replace(LINE, " ").replace("\r", " ").trim()
        return if (s.length > 80) s.substring(0, 80) else s
    }
}
