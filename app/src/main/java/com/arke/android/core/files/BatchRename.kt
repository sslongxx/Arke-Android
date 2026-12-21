package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

/** 批量重命名规则：纯函数，界面可以直接用它生成预览。 */
interface RenameRule {
    /** 第 [index] 项（从 0 开始）的新名字。 */
    fun newName(original: String, index: Int): String

    /** 前缀 + 序号（如 `旅行_001.jpg`）。[keepExtension] 为 true 时保留原扩展名。 */
    data class Numbered(
        val prefix: String,
        val start: Int,
        val digits: Int,
        val keepExtension: Boolean,
    ) : RenameRule {
        override fun newName(original: String, index: Int): String {
            val dot = original.lastIndexOf('.')
            val ext = if (keepExtension && dot > 0) original.substring(dot) else ""
            val number = (start + index).toString().padStart(digits.coerceIn(1, 6), '0')
            return prefix + number + ext
        }
    }

    /** 把原名（不含扩展名）里的 [find] 替换成 [replacement]。 */
    data class Replace(val find: String, val replacement: String) : RenameRule {
        override fun newName(original: String, index: Int): String {
            if (find.isEmpty()) return original
            val dot = original.lastIndexOf('.')
            val base = if (dot > 0) original.substring(0, dot) else original
            val ext = if (dot > 0) original.substring(dot) else ""
            return base.replace(find, replacement) + ext
        }
    }
}

data class RenamePreview(
    val entry: Entry,
    val newName: String,
    val changed: Boolean,
)

data class RenamePlan(
    val previews: List<RenamePreview>,
    val error: String? = null,
) {
    val changedCount: Int get() = previews.count { it.changed }
}

/**
 * 生成批量重命名计划：遇到和未选中的同级项、或本批前面的目标重名时，自动加「 (1)」序号，
 * 保证每个目标名唯一；名字非法（空、含 /）时在 [RenamePlan.error] 里说明。
 */
fun planBatchRename(
    entries: List<Entry>,
    rule: RenameRule,
    reservedNames: Set<String>,
): RenamePlan {
    if (entries.isEmpty()) return RenamePlan(emptyList(), "没有选中项目")
    val raws = entries.mapIndexed { index, entry -> rule.newName(entry.name, index) }
    var error: String? = null
    raws.forEachIndexed { index, raw ->
        NodeIo.validateFileName(raw)?.let { msg ->
            if (error == null) error = "「${raw.ifBlank { entries[index].name }}」$msg"
        }
    }
    val changed = entries.indices.map { raws[it] != entries[it].name }
    // 不会改名的项（含未选中的同级项）占着原名；会改名的项执行时先统一改成临时名，所以原名会腾出来
    val reserved = mutableSetOf<String>().apply {
        reservedNames.forEach { add(it.lowercase()) }
        entries.indices.filter { !changed[it] }.forEach { add(entries[it].name.lowercase()) }
    }
    val used = mutableSetOf<String>()
    val previews = mutableListOf<RenamePreview>()
    entries.forEachIndexed { index, entry ->
        if (!changed[index]) {
            previews += RenamePreview(entry, entry.name, changed = false)
            return@forEachIndexed
        }
        val candidate = if (error != null) raws[index] else uniqueAmong(raws[index], reserved, used)
        used += candidate.lowercase()
        previews += RenamePreview(entry, candidate, changed = candidate != entry.name)
    }
    return RenamePlan(previews, error)
}

private fun uniqueAmong(desired: String, reserved: Set<String>, used: Set<String>): String {
    fun free(name: String) = name.lowercase() !in reserved && name.lowercase() !in used
    if (free(desired)) return desired
    val dot = desired.lastIndexOf('.')
    val base = if (dot > 0) desired.substring(0, dot) else desired
    val ext = if (dot > 0) desired.substring(dot) else ""
    var n = 1
    while (true) {
        val candidate = "$base ($n)$ext"
        if (free(candidate)) return candidate
        n++
    }
}
