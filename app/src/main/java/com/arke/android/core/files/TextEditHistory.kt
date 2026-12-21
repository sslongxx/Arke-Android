package com.arke.android.core.files

/** 一次文本改动：在 [start] 处删掉 [removed]，再插入 [inserted]。 */
data class TextEdit(val start: Int, val removed: String, val inserted: String)

/** 把 [edit] 应用到 [text] 上（调用方需保证 [text] 与记录的改动前后状态一致）。 */
fun applyTextEdit(text: String, edit: TextEdit): String =
    text.replaceRange(edit.start, edit.start + edit.removed.length, edit.inserted)

/**
 * 轻量撤销 / 重做栈：只记录改动区间，不存整篇快照；连续输入、连续退格在短时间窗口内合并成一步。
 * 只服务编辑器界面，纯逻辑便于单测。
 */
class TextEditHistory(
    private val maxSteps: Int = 100,
    private val maxChars: Int = 400_000,
    private val mergeWindowMs: Long = 800L,
) {
    private val undoStack = ArrayDeque<TextEdit>()
    private val redoStack = ArrayDeque<TextEdit>()
    private var lastRecordedAt = 0L
    private var totalChars = 0

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** 记录一次用户改动；新改动会清空重做栈。 */
    fun record(edit: TextEdit, now: Long = System.currentTimeMillis()) {
        if (edit.removed.isEmpty() && edit.inserted.isEmpty()) return
        redoStack.clear()
        val last = undoStack.lastOrNull()
        if (last != null && now - lastRecordedAt in 0..mergeWindowMs) {
            val merged = mergeWith(last, edit)
            if (merged != null) {
                undoStack.removeLast()
                totalChars -= last.removed.length + last.inserted.length
                undoStack.addLast(merged)
                totalChars += merged.removed.length + merged.inserted.length
                lastRecordedAt = now
                trim()
                return
            }
        }
        undoStack.addLast(edit)
        totalChars += edit.removed.length + edit.inserted.length
        lastRecordedAt = now
        trim()
    }

    /** 撤销一步，返回需要应用到当前文本上的逆操作；没有可撤销时返回 null。 */
    fun undo(): TextEdit? {
        val edit = undoStack.removeLastOrNull() ?: return null
        totalChars -= edit.removed.length + edit.inserted.length
        redoStack.addLast(edit)
        lastRecordedAt = 0L
        return TextEdit(edit.start, edit.inserted, edit.removed)
    }

    /** 重做一步，返回需要应用到当前文本上的操作；没有可重做时返回 null。 */
    fun redo(): TextEdit? {
        val edit = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(edit)
        totalChars += edit.removed.length + edit.inserted.length
        lastRecordedAt = 0L
        trim()
        return edit
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        lastRecordedAt = 0L
        totalChars = 0
    }

    private fun trim() {
        while (undoStack.size > maxSteps) {
            val dropped = undoStack.removeFirst()
            totalChars -= dropped.removed.length + dropped.inserted.length
        }
        // 单步改动本身就可能超过预算（例如整篇替换），至少保留一步。
        while (totalChars > maxChars && undoStack.size > 1) {
            val dropped = undoStack.removeFirst()
            totalChars -= dropped.removed.length + dropped.inserted.length
        }
    }

    private fun mergeWith(last: TextEdit, next: TextEdit): TextEdit? {
        // 连续输入：在上一次插入的末尾接着插入
        if (last.removed.isEmpty() && last.inserted.isNotEmpty() &&
            next.removed.isEmpty() && next.inserted.isNotEmpty() &&
            next.start == last.start + last.inserted.length
        ) {
            return TextEdit(last.start, "", last.inserted + next.inserted)
        }
        // 连续退格：删除区间向左扩展
        if (last.inserted.isEmpty() && last.removed.isNotEmpty() &&
            next.inserted.isEmpty() && next.removed.isNotEmpty() &&
            next.start + next.removed.length == last.start
        ) {
            return TextEdit(next.start, next.removed + last.removed, "")
        }
        // 连续前向删除：同一个起点，删掉的长度继续增长
        if (last.inserted.isEmpty() && last.removed.isNotEmpty() &&
            next.inserted.isEmpty() && next.removed.isNotEmpty() &&
            next.start == last.start && next.removed.startsWith(last.removed)
        ) {
            return TextEdit(next.start, next.removed, "")
        }
        return null
    }
}
