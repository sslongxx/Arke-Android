package com.arke.android.ui.browser

/**
 * 多选范围选择：从上次选中的项（锚点）到当前滑动到的项之间全部选中。
 * 锚点或目标不在当前列表里时，退化为只选中目标项；目标项缺失时不选中任何项。
 */
internal fun rangeSelectKeys(
    keys: List<String>,
    anchorKey: String?,
    targetKey: String,
): Set<String> {
    val targetIndex = keys.indexOf(targetKey)
    if (targetIndex < 0) return emptySet()
    val anchorIndex = anchorKey?.let { keys.indexOf(it) } ?: -1
    if (anchorIndex < 0) return setOf(targetKey)
    val from = minOf(anchorIndex, targetIndex)
    val to = maxOf(anchorIndex, targetIndex)
    return keys.subList(from, to + 1).toSet()
}
