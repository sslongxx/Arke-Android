package com.arke.android.core.files

/**
 * 编辑器输入增强的纯逻辑：自动缩进、括号 / 引号配对和 Tab 缩进。
 * 不依赖 Android 控件，便于单测；界面层只负责把结果写回 EditText。
 */
object EditorTyping {
    /** 一级缩进。 */
    const val INDENT = "    "

    private val OPENERS = mapOf(
        '(' to ')',
        '[' to ']',
        '{' to '}',
        '"' to '"',
        '\'' to '\'',
        '`' to '`',
    )
    private val QUOTES = setOf('"', '\'', '`')
    private val CLOSERS = setOf(')', ']', '}')
    private val BRACKET_OPENERS = setOf('(', '[', '{')

    /** 需要整段替换的一次输入；选区用字符下标，左闭右开。 */
    data class TypingEdit(
        val start: Int,
        val end: Int,
        val text: String,
        val selectionStart: Int,
        val selectionEnd: Int,
    ) {
        fun replacedText(source: CharSequence): String =
            source.subSequence(start, end).toString()
    }

    sealed interface TypingAction {
        /** 用 [edit] 替换当前选区 / 光标处的文本。 */
        data class Replace(val edit: TypingEdit) : TypingAction

        /** 光标右侧已经是同一个右括号或引号，直接把光标移过去。 */
        data object MoveOver : TypingAction

        /** 按普通字符处理，交给输入法默认逻辑。 */
        data object Ignore : TypingAction
    }

    /**
     * 回车：继承当前行缩进；在 `{`、`[`、`(` 后多加一级，
     * 且右侧是同种右括号时把右括号放到下一行并保持当前行缩进。
     */
    fun newline(source: CharSequence, start: Int, end: Int): TypingEdit {
        val lineStart = lineStartOf(source, start)
        val indent = leadingIndent(source, lineStart, start)
        val newline = lineEnding(source, start)
        val before = source.getOrNull(start - 1)
        val after = if (end < source.length) source[end] else null
        val closing = before?.let { OPENERS[it] }
        val inner = indent + INDENT
        return when {
            before != null && before in BRACKET_OPENERS && after == closing -> {
                val text = newline + inner + newline + indent
                val cursor = start + newline.length + inner.length
                TypingEdit(start, end, text, cursor, cursor)
            }

            before != null && before in BRACKET_OPENERS -> {
                val text = newline + inner
                val cursor = start + text.length
                TypingEdit(start, end, text, cursor, cursor)
            }

            else -> {
                val text = newline + indent
                val cursor = start + text.length
                TypingEdit(start, end, text, cursor, cursor)
            }
        }
    }

    /** 输入单个字符时的配对规则。 */
    fun onChar(source: CharSequence, start: Int, end: Int, ch: Char): TypingAction {
        // 右括号 / 引号：右侧已有同一个字符时跳过去，不重复插入。
        if (start == end && source.getOrNull(start) == ch && (ch in CLOSERS || ch in QUOTES)) {
            return TypingAction.MoveOver
        }
        val closing = OPENERS[ch] ?: return TypingAction.Ignore
        val selected = start != end
        if (ch in QUOTES && !selected && !shouldPairQuote(source, start, ch)) {
            return TypingAction.Ignore
        }
        if (selected) {
            val body = source.subSequence(start, end).toString()
            val text = ch + body + closing
            return TypingAction.Replace(
                TypingEdit(start, end, text, start + 1, start + 1 + body.length),
            )
        }
        // 光标右侧已经是配对右括号时只补左括号，避免出现 `()` 后面再多一个 `)`。
        val text = if (source.getOrNull(start) == closing) ch.toString() else "$ch$closing"
        val cursor = start + 1
        return TypingAction.Replace(TypingEdit(start, start, text, cursor, cursor))
    }

    /** 引号是否应该自动补全：避免在英文单词缩写或已有引号旁多插一个。 */
    fun shouldPairQuote(source: CharSequence, index: Int, quote: Char): Boolean {
        val prev = source.getOrNull(index - 1)
        val next = source.getOrNull(index)
        if (prev == quote || next == quote) return false
        if (prev != null && (prev.isLetterOrDigit() || prev == '_')) return false
        if (next != null && (next.isLetterOrDigit() || next == '_')) return false
        return true
    }

    /**
     * Tab：没有选区时在光标处插入一级缩进；有选区时给涉及的每一行行首加一级缩进。
     * 返回的编辑范围从第一行行首到选区末尾，光标 / 选区按插入的缩进量顺延。
     */
    fun indent(source: CharSequence, start: Int, end: Int): TypingEdit {
        val lo = minOf(start, end).coerceIn(0, source.length)
        val hi = maxOf(start, end).coerceIn(lo, source.length)
        if (lo == hi) {
            return TypingEdit(lo, lo, INDENT, lo + INDENT.length, lo + INDENT.length)
        }
        val blockStart = lineStartOf(source, lo)
        val blockEnd = lineEndOf(source, hi)
        val block = source.subSequence(blockStart, blockEnd).toString()
        if (block.isEmpty()) {
            return TypingEdit(lo, hi, INDENT, lo + INDENT.length, hi + INDENT.length)
        }
        val lineStarts = ArrayList<Int>()
        lineStarts += 0
        for (i in block.indices) {
            if (block[i] == '\n' && i + 1 < block.length) lineStarts += i + 1
        }
        val sb = StringBuilder(block.length + INDENT.length * lineStarts.size)
        var nextLine = 0
        for (i in block.indices) {
            if (nextLine < lineStarts.size && i == lineStarts[nextLine]) {
                sb.append(INDENT)
                nextLine++
            }
            sb.append(block[i])
        }
        val offset = (lo - blockStart).coerceIn(0, block.length)
        val addedBeforeStart = lineStarts.count { it < offset } * INDENT.length
        val totalAdded = lineStarts.size * INDENT.length
        return TypingEdit(
            start = blockStart,
            end = blockEnd,
            text = sb.toString(),
            selectionStart = lo + addedBeforeStart,
            selectionEnd = hi + totalAdded,
        )
    }

    private fun lineStartOf(source: CharSequence, pos: Int): Int {
        val safe = pos.coerceIn(0, source.length)
        var i = safe - 1
        while (i >= 0 && source[i] != '\n') i--
        return i + 1
    }

    private fun lineEndOf(source: CharSequence, pos: Int): Int {
        val safe = pos.coerceIn(0, source.length)
        if (safe > 0 && safe < source.length && source[safe - 1] == '\n') return safe - 1
        var i = safe
        while (i < source.length && source[i] != '\n') i++
        return i
    }

    private fun leadingIndent(source: CharSequence, lineStart: Int, limit: Int): String {
        var i = lineStart
        while (i < limit && (source[i] == ' ' || source[i] == '\t')) i++
        return source.subSequence(lineStart, i).toString()
    }

    private fun lineEnding(source: CharSequence, pos: Int): String {
        val safe = pos.coerceIn(0, source.length)
        val prevNl = source.lastIndexOf('\n', (safe - 1).coerceAtLeast(0))
        if (prevNl > 0 && source[prevNl - 1] == '\r') return "\r\n"
        val nextNl = source.indexOf('\n', safe)
        if (nextNl > 0 && source[nextNl - 1] == '\r') return "\r\n"
        return "\n"
    }
}
