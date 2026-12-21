package com.arke.android.core.files

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** 一次查找命中的区间（左闭右开，字符下标）。 */
data class TextMatch(val start: Int, val end: Int)

/** 查找结果：正常时给出命中列表，正则写法无效或匹配超时时带上中文错误。 */
data class TextSearchResult(
    val matches: List<TextMatch> = emptyList(),
    val error: String? = null,
)

/** 替换结果：整段新文本、替换次数，或错误信息。 */
data class TextReplaceResult(
    val text: String = "",
    val count: Int = 0,
    val error: String? = null,
)

/** 单条命中展开后的替换文本（支持 `$1`、`${name}` 这类分组引用）。 */
data class TextReplacement(
    val text: String? = null,
    val error: String? = null,
)

/**
 * 编辑器查找 / 替换的算法：默认按字面匹配，也可以按 Java 正则匹配。
 * 空查询返回空结果；命中区间互不重叠；结果数量与正则匹配时间都有上限，
 * 避免大文件或灾难性回溯把界面拖住。
 */
object TextSearch {
    /** 一次最多返回多少条命中。 */
    const val MAX_MATCHES = 2000

    /** 正则匹配单次操作的时间上限。 */
    const val REGEX_TIME_BUDGET_MS = 600L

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

    /**
     * 查找命中：`regex = false` 时与 [findAll] 相同；`regex = true` 时按正则查找。
     * 正则无效或匹配超时会返回错误，不抛异常。
     */
    fun find(
        text: String,
        query: String,
        caseSensitive: Boolean = true,
        regex: Boolean = false,
        limit: Int = MAX_MATCHES,
    ): TextSearchResult {
        if (!regex) return TextSearchResult(findAll(text, query, caseSensitive, limit))
        if (query.isEmpty() || text.isEmpty() || limit <= 0) return TextSearchResult()
        val pattern = try {
            compileRegex(query, caseSensitive)
        } catch (e: PatternSyntaxException) {
            return TextSearchResult(error = invalidRegexMessage(e))
        }
        val out = ArrayList<TextMatch>()
        val matcher = pattern.matcher(DeadlineCharSequence(text, deadline()))
        return try {
            while (out.size < limit && matcher.find()) {
                out += TextMatch(matcher.start(), matcher.end())
            }
            TextSearchResult(out)
        } catch (e: RegexTimeout) {
            TextSearchResult(error = TIMEOUT_MESSAGE)
        } catch (e: RuntimeException) {
            TextSearchResult(error = "正则匹配失败：${e.message ?: "语法错误"}")
        }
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

    /**
     * 替换全部命中：`regex = false` 时按字面替换；`regex = true` 时支持分组引用，
     * 替换文本写法有误会返回错误而不是抛异常。
     */
    fun replace(
        text: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean = true,
        regex: Boolean = false,
    ): TextReplaceResult {
        if (query.isEmpty() || text.isEmpty()) return TextReplaceResult(text, 0)
        if (!regex) {
            val after = replaceAll(text, query, replacement, caseSensitive)
            if (after == text) return TextReplaceResult(text, 0)
            return TextReplaceResult(after, countMatches(text, query, caseSensitive))
        }
        val pattern = try {
            compileRegex(query, caseSensitive)
        } catch (e: PatternSyntaxException) {
            return TextReplaceResult(text = text, error = invalidRegexMessage(e))
        }
        val matcher = pattern.matcher(DeadlineCharSequence(text, deadline()))
        val sb = StringBuilder(text.length)
        var count = 0
        return try {
            while (matcher.find()) {
                matcher.appendReplacement(sb, replacement)
                count++
            }
            matcher.appendTail(sb)
            TextReplaceResult(sb.toString(), count)
        } catch (e: RegexTimeout) {
            TextReplaceResult(text = text, error = TIMEOUT_MESSAGE)
        } catch (e: IllegalArgumentException) {
            TextReplaceResult(text = text, error = invalidReplacementMessage(e))
        } catch (e: IndexOutOfBoundsException) {
            TextReplaceResult(text = text, error = invalidReplacementMessage(e))
        } catch (e: RuntimeException) {
            TextReplaceResult(text = text, error = "正则替换失败：${e.message ?: "语法错误"}")
        }
    }

    /**
     * 把某一条正则命中展开成替换文本（例如 `$1` 换成第一个分组）。
     * 调用方先在原文本上找到 [match]，这里按同一位置重新匹配后展开；命中过期会返回错误。
     */
    fun expandReplacement(
        text: String,
        match: TextMatch,
        query: String,
        replacement: String,
        caseSensitive: Boolean = true,
    ): TextReplacement {
        val pattern = try {
            compileRegex(query, caseSensitive)
        } catch (e: PatternSyntaxException) {
            return TextReplacement(error = invalidRegexMessage(e))
        }
        return try {
            val matcher = pattern.matcher(DeadlineCharSequence(text, deadline()))
            if (!matcher.find(match.start) || matcher.start() != match.start || matcher.end() != match.end) {
                return TextReplacement(error = "命中位置已变化，请重新查找")
            }
            val sb = StringBuilder(text.length.coerceAtMost(match.start + 256))
            matcher.appendReplacement(sb, replacement)
            // appendReplacement 会先补上从文本开头到命中起点的内容，截掉后只剩展开结果。
            val expanded = if (sb.length >= match.start) sb.substring(match.start) else ""
            TextReplacement(text = expanded)
        } catch (e: RegexTimeout) {
            TextReplacement(error = TIMEOUT_MESSAGE)
        } catch (e: IllegalArgumentException) {
            TextReplacement(error = invalidReplacementMessage(e))
        } catch (e: IndexOutOfBoundsException) {
            TextReplacement(error = invalidReplacementMessage(e))
        } catch (e: RuntimeException) {
            TextReplacement(error = "正则替换失败：${e.message ?: "语法错误"}")
        }
    }

    private fun compileRegex(query: String, caseSensitive: Boolean): Pattern {
        val flags = if (caseSensitive) 0 else Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        return Pattern.compile(query, flags)
    }

    private fun deadline(): Long = System.nanoTime() + REGEX_TIME_BUDGET_MS * 1_000_000L

    private fun invalidRegexMessage(e: PatternSyntaxException): String =
        "正则表达式无效：${e.description ?: "语法错误"}"

    private fun invalidReplacementMessage(e: RuntimeException): String =
        "替换文本格式不正确（请检查 $ 分组引用与反斜杠）：${e.message ?: "格式错误"}"

    private const val TIMEOUT_MESSAGE = "正则匹配超时，请简化表达式后重试"

    private class RegexTimeout : RuntimeException()

    /**
     * 给 Matcher 提供带超时的字符序列：每访问若干字符检查一次截止时间，
     * 遇到灾难性回溯时能及时退出，而不是卡死工作线程。
     */
    private class DeadlineCharSequence(
        private val text: String,
        private val deadlineNanos: Long,
    ) : CharSequence {
        private var reads = 0

        override val length: Int get() = text.length

        override fun get(index: Int): Char {
            if (++reads and 0x3FF == 0 && System.nanoTime() > deadlineNanos) throw RegexTimeout()
            return text[index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            text.subSequence(startIndex, endIndex)

        override fun toString(): String = text
    }
}
