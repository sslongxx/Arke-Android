package com.arke.android.core.files

/** 语法高亮分词的类型，对应原生层返回的 kind 值 0–3。 */
enum class SyntaxKind { COMMENT, STRING, NUMBER, KEYWORD }

/** 一段需要上色的区间：`[start, end)` 是 Kotlin 字符串下标（UTF-16 码元）。 */
data class SyntaxSpan(val start: Int, val end: Int, val kind: SyntaxKind)

/**
 * 把原生层返回的扁平三元组 `[start, end, kind, ...]` 解析成区间列表。
 * 越界的区间会被裁到 `[0, length]`，未知 kind 或空区间直接跳过。
 */
fun parseSyntaxSpans(raw: IntArray, length: Int): List<SyntaxSpan> {
    if (raw.isEmpty() || length <= 0) return emptyList()
    val out = ArrayList<SyntaxSpan>(raw.size / 3)
    var i = 0
    while (i + 2 < raw.size) {
        val start = raw[i].coerceIn(0, length)
        val end = raw[i + 1].coerceIn(start, length)
        val kind = when (raw[i + 2]) {
            0 -> SyntaxKind.COMMENT
            1 -> SyntaxKind.STRING
            2 -> SyntaxKind.NUMBER
            3 -> SyntaxKind.KEYWORD
            else -> null
        }
        if (kind != null && end > start) out += SyntaxSpan(start, end, kind)
        i += 3
    }
    return out
}
