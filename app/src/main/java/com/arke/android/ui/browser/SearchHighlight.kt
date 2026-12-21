package com.arke.android.ui.browser

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.arke.android.core.files.queryTokens

/** 只取用于高亮的纯关键词：去掉条件词（ext:/size:/…）、否定词与逻辑符号。 */
internal fun highlightTokens(query: String): List<String> =
    queryTokens(query)
        .map { it.trim('"', '\'') }
        .filter { token ->
            token.isNotEmpty() &&
                !token.contains(':') &&
                !token.startsWith("-") &&
                !token.startsWith("!") &&
                token != "|" &&
                !token.equals("OR", ignoreCase = true)
        }

/** 把 [text] 里命中关键词的部分标成主题色加粗。 */
internal fun buildHighlighted(text: String, tokens: List<String>, color: Color): AnnotatedString {
    if (tokens.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase()
    val marks = BooleanArray(text.length)
    var any = false
    for (token in tokens) {
        val needle = token.lowercase()
        if (needle.isEmpty()) continue
        var from = 0
        while (from <= lower.length - needle.length) {
            val idx = lower.indexOf(needle, from)
            if (idx < 0) break
            for (i in idx until idx + needle.length) marks[i] = true
            any = true
            from = idx + needle.length.coerceAtLeast(1)
        }
    }
    if (!any) return AnnotatedString(text)
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val start = i
            val mark = marks[i]
            while (i < text.length && marks[i] == mark) i++
            if (mark) {
                withStyle(SpanStyle(background = color.copy(alpha = 0.24f), fontWeight = FontWeight.SemiBold)) {
                    append(text.substring(start, i))
                }
            } else {
                append(text.substring(start, i))
            }
        }
    }
}
