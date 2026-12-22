package com.arke.android.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkeTextButton

@Composable
internal fun SelectionBar(
    singleSelected: Boolean,
    dualMode: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onCopyOther: () -> Unit,
    onMoveOther: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
) {
    val c = Arke.colors
    Surface(color = c.ground) {
        Column {
            ArkeHairline()
            val base = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp)
            if (dualMode) {
                Row(modifier = base.horizontalScroll(rememberScrollState())) {
                    SelectionAction("复制", R.drawable.ic_arke_copy, onClick = onCopy, modifier = Modifier.width(72.dp))
                    SelectionAction("移动", R.drawable.ic_arke_cut, onClick = onMove, modifier = Modifier.width(72.dp))
                    SelectionAction("复制到另栏", R.drawable.ic_arke_copy, onClick = onCopyOther, modifier = Modifier.width(88.dp))
                    SelectionAction("移到另栏", R.drawable.ic_arke_cut, onClick = onMoveOther, modifier = Modifier.width(88.dp))
                    SelectionAction("重命名", R.drawable.ic_arke_rename, onClick = onRename, modifier = Modifier.width(72.dp))
                    SelectionAction("删除", R.drawable.ic_arke_trash, danger = true, onClick = onDelete, modifier = Modifier.width(72.dp))
                    SelectionAction("分享", R.drawable.ic_arke_open_with, onClick = onShare, modifier = Modifier.width(72.dp))
                    SelectionAction("压缩", R.drawable.ic_arke_zip, onClick = onCompress, modifier = Modifier.width(72.dp))
                    SelectionAction("属性", R.drawable.ic_arke_info, enabled = singleSelected, onClick = onProperties, modifier = Modifier.width(72.dp))
                }
            } else {
                Row(modifier = base) {
                    SelectionAction("复制", R.drawable.ic_arke_copy, onClick = onCopy, modifier = Modifier.weight(1f))
                    SelectionAction("移动", R.drawable.ic_arke_cut, onClick = onMove, modifier = Modifier.weight(1f))
                    SelectionAction("重命名", R.drawable.ic_arke_rename, onClick = onRename, modifier = Modifier.weight(1f))
                    SelectionAction("删除", R.drawable.ic_arke_trash, danger = true, onClick = onDelete, modifier = Modifier.weight(1f))
                    SelectionAction("分享", R.drawable.ic_arke_open_with, onClick = onShare, modifier = Modifier.weight(1f))
                    SelectionAction("压缩", R.drawable.ic_arke_zip, onClick = onCompress, modifier = Modifier.weight(1f))
                    SelectionAction("属性", R.drawable.ic_arke_info, enabled = singleSelected, onClick = onProperties, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(
    label: String,
    icon: Int,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    val tint = when {
        !enabled -> c.disabled
        danger -> c.danger
        else -> c.ink
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ClipboardBar(
    clipboard: Clipboard,
    canPaste: Boolean,
    onPaste: () -> Unit,
    onClear: () -> Unit,
) {
    val c = Arke.colors
    Surface(color = c.overlay) {
        Column {
            ArkeHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_paste),
                    contentDescription = null,
                    tint = c.signal,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (clipboard.move) "待移动 ${clipboard.entries.size} 项" else "已复制 ${clipboard.entries.size} 项",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArkeTextButton(text = "粘贴到此", onClick = onPaste, enabled = canPaste)
                IconButton(onClick = onClear) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_close),
                        contentDescription = "清空剪贴板",
                        tint = c.muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
