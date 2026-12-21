package com.arke.android.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.ui.theme.Arke

/**
 * 编辑器里的查找 / 替换面板：两行紧凑输入（查找、替换为），支持区分大小写、
 * 上一个 / 下一个、替换当前与全部替换；只读文件只显示查找行。
 */
@Composable
internal fun FindReplacePanel(
    query: String,
    onQueryChange: (String) -> Unit,
    replacement: String,
    onReplacementChange: (String) -> Unit,
    caseSensitive: Boolean,
    onCaseSensitiveChange: (Boolean) -> Unit,
    regex: Boolean,
    onRegexChange: (Boolean) -> Unit,
    error: String?,
    matchCount: Int,
    matchIndex: Int,
    readOnly: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.paper),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FindField(
                value = query,
                onValueChange = onQueryChange,
                hint = "查找",
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when {
                    query.isEmpty() -> ""
                    matchCount == 0 -> "无结果"
                    else -> "${matchIndex + 1}/$matchCount"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (matchCount == 0 && query.isNotEmpty()) c.danger else c.muted,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            TextButton(
                onClick = { onCaseSensitiveChange(!caseSensitive) },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            ) {
                Text(
                    text = "Aa",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (caseSensitive) c.signal else c.muted,
                )
            }
            TextButton(
                onClick = { onRegexChange(!regex) },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            ) {
                Text(
                    text = ".*",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (regex) c.signal else c.muted,
                )
            }
            IconButton(onClick = onPrev, enabled = matchCount > 0, modifier = Modifier.size(34.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_arrow_up),
                    contentDescription = "上一个",
                    tint = if (matchCount > 0) c.ink else c.disabled,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onNext, enabled = matchCount > 0, modifier = Modifier.size(34.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_arrow_down),
                    contentDescription = "下一个",
                    tint = if (matchCount > 0) c.ink else c.disabled,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_close),
                    contentDescription = "关闭查找",
                    tint = c.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = c.danger,
                maxLines = 2,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
            )
        }
        if (!readOnly) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FindField(
                    value = replacement,
                    onValueChange = onReplacementChange,
                    hint = "替换为",
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onReplace, enabled = matchCount > 0) {
                    Text("替换", color = if (matchCount > 0) c.ink else c.disabled)
                }
                TextButton(onClick = onReplaceAll, enabled = matchCount > 0) {
                    Text("全部", color = if (matchCount > 0) c.signal else c.disabled)
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(c.line),
        )
    }
}

@Composable
private fun FindField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    val shape = RoundedCornerShape(8.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = c.ink),
        cursorBrush = SolidColor(c.signal),
        modifier = modifier
            .background(c.ground, shape)
            .border(1.dp, c.line, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.subtle,
                        maxLines = 1,
                    )
                }
                inner()
            }
        },
    )
}
