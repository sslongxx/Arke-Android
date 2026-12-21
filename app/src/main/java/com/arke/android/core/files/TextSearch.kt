package com.arke.android.core.files

/** 一次查找命中的区间（左闭右开，字符下标）。 */
data class TextMatch(val start: Int, val end: Int)

/**
 * 编辑器查找 / 替换的纯文本算法：按字面匹配，不解析正则。
 * 空查询返回空结果；命中区间互不重叠；结果数量有上限，避免大文件里反复查找拖慢界面。
 */
object TextSearch {
    /** 一次最多返回多少条命中。 */
    const val MAX_MATCHES = 2000

    fun findAll(
        text: String,
        query: String,
        caseSensitive: Boolean = true,
        limit: Int = MAX_MATCHES,
    ): List<TextMatch> {
        if (query.isEmpty() || text.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<TextMatch>()
        var from = 0
        while (out.size < limit) {
            val idx = text.indexOf(query, from, ignoreCase = !caseSensitive)
            if (idx < 0) break
            out += TextMatch(idx, idx + query.length)
            from = idx + query.length
        }
        return out
    }

    /** 统计 [text] 里有多少处命中（不保存区间，大文件也不会分配大量对象）。 */
    fun countMatches(text: String, query: String, caseSensitive: Boolean = true): Int {
        if (query.isEmpty() || text.isEmpty()) return 0
        var count = 0
        var from = 0
        while (true) {
            val idx = text.indexOf(query, from, ignoreCase = !caseSensitive)
            if (idx < 0) break
            count++
            from = idx + query.length
        }
        return count
    }

    /** 把 [text] 里全部命中替换成 [replacement]，返回替换后的整段文本；不命中时原样返回。 */
    fun replaceAll(
        text: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean = true,
    ): String {
        if (query.isEmpty() || text.isEmpty()) return text
        val first = text.indexOf(query, 0, ignoreCase = !caseSensitive)
        if (first < 0) return text
        val sb = StringBuilder(text.length.coerceAtLeast(16))
        var cursor = 0
        var from = first
        while (from >= 0) {
            val end = from + query.length
            sb.append(text, cursor, from)
            sb.append(replacement)
            cursor = end
            from = text.indexOf(query, end, ignoreCase = !caseSensitive)
        }
        sb.append(text, cursor, text.length)
        return sb.toString()
    }
}
