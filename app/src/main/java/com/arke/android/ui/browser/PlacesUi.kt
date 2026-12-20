package com.arke.android.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.core.PlaceRef
import kotlinx.coroutines.launch

/** 顶部标签页条：每个标签页记录一组栏（单栏 1 个，双栏 2 个），右端固定双栏开关。 */
@Composable
internal fun TabStrip(
    tabs: List<TabInfo>,
    activeTabId: Int,
    dualMode: Boolean,
    onSelect: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onAdd: () -> Unit,
    onToggleDual: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 1.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    val active = tab.id == activeTabId
                    val bg = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
                    val fg = if (active) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(
                        modifier = Modifier
                            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                            .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                            .background(bg)
                            .clickable { onSelect(tab.id) }
                            .padding(start = 12.dp, end = if (tabs.size > 1) 2.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 132.dp),
                        )
                        if (tabs.size > 1) {
                            IconButton(onClick = { onClose(tab.id) }, modifier = Modifier.size(26.dp)) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "关闭标签页",
                                    tint = fg,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onAdd, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "新建标签页",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(onClick = onToggleDual, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Filled.VerticalSplit,
                    contentDescription = if (dualMode) "退出双栏模式" else "双栏模式",
                    tint = if (dualMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** 双栏模式下每个栏顶部的标题条：点一下激活该栏，点右侧图标打开路径跳转。 */
@Composable
internal fun PaneHeader(
    state: PaneUiState,
    active: Boolean,
    onActivate: () -> Unit,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val dot = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Surface(color = bg, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onActivate)
                .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.placeName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.placePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            IconButton(onClick = onJump, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Filled.LocationOn,
                    contentDescription = "跳转路径",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlacesSheet(
    bookmarks: List<PlaceRef>,
    recents: List<PlaceRef>,
    describe: (PlaceRef) -> String,
    canBookmarkCurrent: Boolean,
    onAddCurrent: () -> Unit,
    onOpen: (PlaceRef) -> Unit,
    onPin: (PlaceRef) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onClearRecents: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "书签与最近",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onAddCurrent, enabled = canBookmarkCurrent) {
                    Text("添加当前文件夹")
                }
            }
            LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                item(key = "section:bookmarks") {
                    SectionLabel("书签")
                }
                if (bookmarks.isEmpty()) {
                    item(key = "empty:bookmarks") {
                        EmptyHint("还没有书签。进到常用文件夹后点右上角菜单的「添加书签」。")
                    }
                }
                items(bookmarks, key = { "b:${it.key}" }) { ref ->
                    val location = remember(ref) { describe(ref) }
                    PlaceRow(
                        ref = ref,
                        location = location,
                        leading = Icons.Filled.Bookmark,
                        trailingIcon = Icons.Filled.Close,
                        trailingDesc = "移除书签",
                        onClick = { onOpen(ref) },
                        onTrailing = { onRemoveBookmark(ref.key) },
                    )
                }
                item(key = "section:recents") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "最近",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        if (recents.isNotEmpty()) {
                            TextButton(onClick = onClearRecents) { Text("清空") }
                        }
                    }
                }
                if (recents.isEmpty()) {
                    item(key = "empty:recents") {
                        EmptyHint("还没有访问记录。")
                    }
                }
                items(recents, key = { "r:${it.key}" }) { ref ->
                    val location = remember(ref) { describe(ref) }
                    PlaceRow(
                        ref = ref,
                        location = location,
                        leading = Icons.Filled.History,
                        trailingIcon = Icons.Filled.BookmarkBorder,
                        trailingDesc = "加入书签",
                        onClick = { onOpen(ref) },
                        onTrailing = { onPin(ref) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun PlaceRow(
    ref: PlaceRef,
    location: String,
    leading: ImageVector,
    trailingIcon: ImageVector,
    trailingDesc: String,
    onClick: () -> Unit,
    onTrailing: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = leading,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = ref.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (location.isNotEmpty() && location != ref.label) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
        IconButton(onClick = onTrailing) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = trailingDesc,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 跳转路径对话框：输入路径后由调用方解析，返回错误文案则留在对话框里提示。 */
@Composable
internal fun PathJumpDialog(
    initialText: String,
    currentLocation: String,
    onDismiss: () -> Unit,
    onSubmit: suspend (String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(initialText) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        if (!busy && text.isNotBlank()) {
            busy = true
            scope.launch {
                val err = onSubmit(text)
                busy = false
                if (err == null) onDismiss() else error = err
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("跳转路径") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "当前位置：$currentLocation",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    singleLine = true,
                    label = { Text("路径") },
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "支持 /storage/emulated/0/DCIM、内部存储/Download、应用专属目录/Arke，或相对当前目录的 ../文件夹。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = !busy && text.isNotBlank()) {
                Text(if (busy) "跳转中…" else "跳转")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        },
    )
}
