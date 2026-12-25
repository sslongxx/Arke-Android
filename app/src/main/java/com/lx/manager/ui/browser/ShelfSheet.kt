package com.lx.manager.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lx.manager.R
import com.lx.manager.core.prefs.EntryRef
import com.lx.manager.ui.icons.ArkeNameIcon
import com.lx.manager.ui.theme.Arke
import com.lx.manager.ui.theme.ArkePrimaryButton
import com.lx.manager.ui.theme.ArkeSecondaryButton
import com.lx.manager.ui.theme.ArkeTextButton

/**
 * 暂存架底部面板：跨目录收集的文件 / 文件夹列表。
 * 可把全部项复制或移动到当前文件夹，也可逐项移除、清空或点开定位。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShelfSheet(
    items: List<EntryRef>,
    canPaste: Boolean,
    onCopyHere: () -> Unit,
    onMoveHere: () -> Unit,
    onOpen: (EntryRef) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Arke.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.overlay,
        contentColor = c.ink,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.lineStrong) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "暂存架",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.ink,
                    )
                    Text(
                        text = if (items.isEmpty()) {
                            "暂存要复制或移动的文件与文件夹，不会改动原文件"
                        } else {
                            "${items.size} 项 · 不移动原文件，可随时复制或移动到当前文件夹"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                }
                if (items.isNotEmpty()) {
                    ArkeTextButton(text = "清空", onClick = onClear, danger = true)
                }
            }

            if (items.isEmpty()) {
                Text(
                    text = "暂存架是空的。\n长按或进入多选后点「暂存」，就能先把文件或文件夹放到这里；" +
                        "切到别的文件夹，再从「更多 → 暂存架」里复制或移动过来。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            } else {
                Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ArkePrimaryButton(
                    text = "复制到此",
                    onClick = onCopyHere,
                    enabled = canPaste,
                    modifier = Modifier.weight(1f),
                )
                ArkeSecondaryButton(
                    text = "移动到此",
                    onClick = onMoveHere,
                    enabled = canPaste,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!canPaste) {
                Text(
                    text = "先进入一个文件夹，再复制或移动暂存架里的项目。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }

            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(items, key = { it.key }) { ref ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpen(ref) }
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArkeNameIcon(name = ref.name, isDirectory = ref.isDirectory, size = 24.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ref.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = c.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (ref.location.isNotBlank() && ref.location != ref.name) {
                                Text(
                                    text = ref.location,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.MiddleEllipsis,
                                )
                            }
                        }
                        IconButton(onClick = { onRemove(ref.key) }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arke_close),
                                contentDescription = "从暂存架移除 ${ref.name}",
                                tint = c.muted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
            }
        }
    }
}
