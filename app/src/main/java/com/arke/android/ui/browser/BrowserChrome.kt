package com.arke.android.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.prefs.PlaceRef
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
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
    val c = Arke.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 不要用 fillMaxSize：外层是 heightIn(min)，会被撑到整屏高，把下面的列表区挤成 0 高。
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.Bottom,
        ) {
            tabs.forEach { tab ->
                val active = tab.id == activeTabId
                val bg = if (active) c.paper else Color.Transparent
                val fg = if (active) c.ink else c.muted
                val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                Row(
                    modifier = Modifier
                        .padding(start = 3.dp, top = 4.dp)
                        .clip(shape)
                        .background(bg)
                        .then(if (active) Modifier.border(1.dp, c.line, shape) else Modifier)
                        .clickable { onSelect(tab.id) }
                        .padding(start = 10.dp, end = if (tabs.size > 1) 2.dp else 10.dp)
                        .heightIn(min = 30.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 112.dp),
                    )
                    if (tabs.size > 1) {
                        IconButton(onClick = { onClose(tab.id) }, modifier = Modifier.size(22.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arke_close),
                                contentDescription = "关闭标签页",
                                tint = c.muted,
                                modifier = Modifier.size(10.dp),
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onAdd, modifier = Modifier.size(30.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_plus),
                    contentDescription = "新建标签页",
                    tint = c.muted,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        IconButton(onClick = onToggleDual, modifier = Modifier.size(32.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_split),
                contentDescription = if (dualMode) "退出双栏模式" else "双栏模式",
                tint = if (dualMode) c.signal else c.muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 双栏模式下每个栏顶部的标题条：左上角是该栏自己的返回键（多选时变为退出多选），
 * 中间是名称与路径，右侧是路径跳转；点标题任意处激活该栏。
 */
@Composable
internal fun PaneHeader(
    state: PaneUiState,
    active: Boolean,
    onActivate: () -> Unit,
    onBack: () -> Unit,
    onClearSelection: () -> Unit,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    Surface(color = if (active) c.signalWash else Color.Transparent, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onActivate)
                .padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                state.selectedKeys.isNotEmpty() -> IconButton(onClick = onClearSelection, modifier = Modifier.size(30.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_close),
                        contentDescription = "退出多选",
                        tint = c.ink,
                        modifier = Modifier.size(15.dp),
                    )
                }

                state.canGoUp -> IconButton(onClick = onBack, modifier = Modifier.size(30.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_arrow_left),
                        contentDescription = "返回上一级目录",
                        tint = if (active) c.ink else c.muted,
                        modifier = Modifier.size(17.dp),
                    )
                }

                else -> Spacer(Modifier.width(30.dp))
            }
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (active) c.signal else c.subtle),
            )
            Spacer(Modifier.width(7.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.placeName,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) c.ink else c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.placePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            IconButton(onClick = onJump, modifier = Modifier.size(30.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_copy_path),
                    contentDescription = "跳转路径",
                    modifier = Modifier.size(15.dp),
                    tint = c.muted,
                )
            }
        }
        ArkeHairline()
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
                    .padding(start = 20.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "书签与最近",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                )
                ArkeTextButton(
                    text = "添加当前文件夹",
                    onClick = onAddCurrent,
                    enabled = canBookmarkCurrent,
                )
            }
            LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                item(key = "section:bookmarks") {
                    SectionLabel("书签")
                }
                if (bookmarks.isEmpty()) {
                    item(key = "empty:bookmarks") {
                        EmptyHint("还没有书签。点右上角「添加当前文件夹」，或进入常用文件夹后在书签面板里添加。")
                    }
                }
                items(bookmarks, key = { "b:${it.key}" }) { ref ->
                    val location = remember(ref) { describe(ref) }
                    PlaceRow(
                        ref = ref,
                        location = location,
                        leading = R.drawable.ic_arke_pin,
                        trailingIcon = R.drawable.ic_arke_close,
                        trailingDesc = "移除书签",
                        onClick = { onOpen(ref) },
                        onTrailing = { onRemoveBookmark(ref.key) },
                    )
                }
                item(key = "section:recents") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 10.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "最近",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = c.muted,
                            modifier = Modifier.weight(1f),
                        )
                        if (recents.isNotEmpty()) {
                            ArkeTextButton(text = "清空", onClick = onClearRecents)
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
                        leading = R.drawable.ic_arke_history,
                        trailingIcon = R.drawable.ic_arke_pin,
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
        style = MaterialTheme.typography.labelMedium,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        color = Arke.colors.muted,
        modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = Arke.colors.muted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun PlaceRow(
    ref: PlaceRef,
    location: String,
    leading: Int,
    trailingIcon: Int,
    trailingDesc: String,
    onClick: () -> Unit,
    onTrailing: () -> Unit,
) {
    val c = Arke.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(leading),
            contentDescription = null,
            tint = c.signal,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = ref.label,
                style = MaterialTheme.typography.bodyLarge,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (location.isNotEmpty() && location != ref.label) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
        IconButton(onClick = onTrailing) {
            Icon(
                painter = painterResource(trailingIcon),
                contentDescription = trailingDesc,
                tint = c.muted,
                modifier = Modifier.size(17.dp),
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
    val c = Arke.colors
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

    ArkeDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = "跳转路径",
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss, enabled = !busy)
            ArkePrimaryButton(
                text = if (busy) "跳转中…" else "跳转",
                onClick = submit,
                enabled = !busy && text.isNotBlank(),
            )
        },
    ) {
        Text(
            text = "当前位置：$currentLocation",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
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
                style = MaterialTheme.typography.bodySmall,
                color = c.danger,
            )
        }
        Text(
            text = "支持 /storage/emulated/0/DCIM、内部存储/Download、应用专属目录/Arke，或相对当前目录的 ../文件夹。",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
        )
    }
}
