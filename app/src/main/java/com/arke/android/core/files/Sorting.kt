package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import com.arke.android.nativebridge.ArkeNative
import java.util.Locale

/** 排序字段；`code` 与 Rust 桥接层的 `column_of` 对应：0 名称、1 修改时间、2 类型、3 大小。 */
enum class SortColumn(val label: String, val code: Int, val startsAscending: Boolean) {
    NAME("名称", 0, true),
    MODIFIED("修改时间", 1, false),
    TYPE("类型", 2, true),
    SIZE("大小", 3, false),
}

/**
 * 排序设置，对应 `arke-core::sort::SortSpec`。
 * [mixed] 为 false（默认）时文件夹单独成块排在前面；为 true 时文件夹与文件一起排。
 */
data class SortOrder(
    val column: SortColumn = SortColumn.NAME,
    val ascending: Boolean = true,
    val mixed: Boolean = false,
) {
    /** 点同一列切换升降序；换列时采用该列的默认方向。 */
    fun toggled(column: SortColumn): SortOrder =
        if (column == this.column) copy(ascending = !ascending)
        else copy(column = column, ascending = column.startsAscending)
}

data class FilterResult(val entries: List<Entry>, val similar: Int)

/**
 * 用 `arke-core::sort::SortSpec` 排序（自然序、文件夹成块、类型排序都由内核比较器决定）。
 * 原生库不可用时退回 Kotlin 的简化比较器，保证界面还能用。
 */
fun sortEntries(entries: List<Entry>, order: SortOrder): List<Entry> {
    if (entries.size < 2) return entries
    val indices = ArkeNative.sortIndices(order, entries)
    if (indices != null && indices.size == entries.size && indices.all { it in entries.indices }) {
        return indices.map { entries[it] }
    }
    return entries.sortedWith { a, b -> fallbackCompare(a, b, order) }
}

/**
 * 当前目录筛选，走 `arke-core::filter::filter_by_query`：
 * 支持 `ext:` `size:` `dm:` `type:` `file:` `folder:` 等语法、拼音首字母与模糊近似匹配。
 * 返回的 [FilterResult.similar] 是其中「只按字母顺序近似匹配」的条数。
 */
fun filterEntries(entries: List<Entry>, query: String, similar: Boolean = true): FilterResult {
    if (query.isBlank() || entries.isEmpty()) return FilterResult(entries, 0)
    val raw = ArkeNative.filterIndices(entries, query, similar)
    if (raw != null && raw.isNotEmpty()) {
        val picked = ArrayList<Entry>(raw.size - 1)
        for (i in 1 until raw.size) {
            val index = raw[i]
            if (index in entries.indices) picked += entries[index]
        }
        return FilterResult(picked, raw[0])
    }
    // 原生库不可用时的兜底：简单的包含匹配
    val needle = query.trim()
    return FilterResult(entries.filter { it.name.contains(needle, ignoreCase = true) }, 0)
}

private fun fallbackCompare(a: Entry, b: Entry, order: SortOrder): Int {
    if (!order.mixed) {
        val groupA = if (a.isDirectory) 0 else 1
        val groupB = if (b.isDirectory) 0 else 1
        if (groupA != groupB) return groupA - groupB
    }
    var cmp = when (order.column) {
        SortColumn.NAME -> naturalCompare(a.name, b.name)
        SortColumn.MODIFIED -> compareValues(a.modifiedAt ?: -1L, b.modifiedAt ?: -1L)
        SortColumn.SIZE -> compareValues(a.sizeBytes ?: -1L, b.sizeBytes ?: -1L)
        SortColumn.TYPE -> naturalCompare(extensionOf(a.name), extensionOf(b.name))
    }
    if (cmp == 0) cmp = naturalCompare(a.name, b.name)
    return if (order.ascending) cmp else -cmp
}

/** 自然序：数字段按数值比（file2 < file10），忽略大小写。 */
private fun naturalCompare(a: String, b: String): Int {
    val x = a.lowercase(Locale.ROOT)
    val y = b.lowercase(Locale.ROOT)
    var i = 0
    var j = 0
    while (i < x.length && j < y.length) {
        val cx = x[i]
        val cy = y[j]
        if (cx.isDigit() && cy.isDigit()) {
            val si = i
            val sj = j
            while (i < x.length && x[i].isDigit()) i++
            while (j < y.length && y[j].isDigit()) j++
            val nx = x.substring(si, i).trimStart('0')
            val ny = y.substring(sj, j).trimStart('0')
            if (nx.length != ny.length) return nx.length - ny.length
            val digits = nx.compareTo(ny)
            if (digits != 0) return digits
            continue
        }
        if (cx != cy) return cx.compareTo(cy)
        i++
        j++
    }
    return (x.length - i) - (y.length - j)
}
