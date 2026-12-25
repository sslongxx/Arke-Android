package com.lx.manager.ui.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.lx.manager.R
import com.lx.manager.core.files.SortColumn
import com.lx.manager.core.prefs.ViewMode
import com.lx.manager.ui.theme.Arke

/** 工具栏上的独立排序按钮：点开与「更多」菜单里相同的排序选项。 */
@Composable
internal fun SortToolbarMenuButton(
    viewModel: BrowserViewModel,
    activeState: PaneUiState,
    activePaneId: Int,
) {
    val c = Arke.colors
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(40.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_sort),
                contentDescription = "排序",
                tint = c.ink,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Text(
                text = if (activeState.sortOrder.mixed) "排序（文件夹与文件一起）" else "排序（文件夹在前）",
                style = MaterialTheme.typography.labelSmall,
                color = c.muted,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            SortColumn.entries.forEach { column ->
                val active = activeState.sortOrder.column == column
                DropdownMenuItem(
                    text = { Text(column.label) },
                    onClick = { viewModel.setSortColumn(activePaneId, column) },
                    trailingIcon = {
                        if (active) {
                            Text(
                                text = if (activeState.sortOrder.ascending) "↑" else "↓",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.signal,
                            )
                        }
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("文件夹与文件一起排序") },
                onClick = { viewModel.toggleMixedSort(activePaneId) },
                trailingIcon = {
                    if (activeState.sortOrder.mixed) {
                        Icon(painterResource(R.drawable.ic_arke_check), contentDescription = null, tint = c.signal)
                    }
                },
            )
        }
    }
}

/**
 * 顶栏右上角「更多」菜单：新建 / 跳转 / 书签 / 双栏 / 标签页 / 视图 / 隐藏文件 / 排序，
 * 以及任务、回收站与设置。打开授权文件夹、重建全盘索引、网络位置管理与关于等低频选项
 * 收在设置页里。
 */
@Composable
internal fun BrowserOverflowMenu(
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    viewModel: BrowserViewModel,
    ui: BrowserUiState,
    activeState: PaneUiState,
    activePaneId: Int,
    activeTaskCount: Int,
    onNewFolder: () -> Unit,
    onJump: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    isCurrentFolderPinned: Boolean = false,
    onTogglePinCurrent: () -> Unit = {},
    onOpenShelf: () -> Unit = {},
) {
    val c = Arke.colors
    Box {
        IconButton(onClick = onOpen, modifier = Modifier.size(40.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_more),
                contentDescription = "更多",
                tint = c.ink,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
            DropdownMenuItem(
                text = { Text("新建标签页") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_plus), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    viewModel.addTab()
                },
            )
            if (!activeState.isVolumesPlace) {
                DropdownMenuItem(
                    text = { Text("新建文件夹") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_arke_folder_plus), contentDescription = null, tint = c.ink) },
                    onClick = {
                        onDismiss()
                        onNewFolder()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("跳转路径…") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_copy_path), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    onJump()
                },
            )
            if (!activeState.isVolumesPlace) {
                DropdownMenuItem(
                    text = { Text("回到存储位置") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_arke_drive), contentDescription = null, tint = c.ink) },
                    onClick = {
                        onDismiss()
                        viewModel.goHome(activePaneId)
                    },
                )
                DropdownMenuItem(
                    text = { Text("添加书签") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_arke_pin), contentDescription = null, tint = c.ink) },
                    onClick = {
                        onDismiss()
                        viewModel.addBookmarkCurrent(activePaneId)
                    },
                )
                DropdownMenuItem(
                    text = { Text(if (isCurrentFolderPinned) "取消置顶当前文件夹" else "收藏置顶当前文件夹") },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_pin),
                            contentDescription = null,
                            tint = if (isCurrentFolderPinned) c.signal else c.ink,
                        )
                    },
                    onClick = {
                        onDismiss()
                        onTogglePinCurrent()
                    },
                )
                DropdownMenuItem(
                    text = { Text("固定当前文件夹到桌面") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_arke_shortcut), contentDescription = null, tint = c.ink) },
                    onClick = {
                        onDismiss()
                        viewModel.pinCurrentFolderToDesktop()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("刷新") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_refresh), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    viewModel.refreshActiveTab()
                },
            )
            DropdownMenuItem(
                text = { Text("双栏模式") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_split), contentDescription = null, tint = c.ink) },
                onClick = { viewModel.setDualMode(!ui.dualMode) },
                trailingIcon = {
                    if (ui.dualMode) Icon(painterResource(R.drawable.ic_arke_check), contentDescription = null, tint = c.signal)
                },
            )
            if (ui.tabs.size > 1) {
                DropdownMenuItem(
                    text = { Text("关闭当前标签页") },
                    onClick = {
                        onDismiss()
                        viewModel.closeTab(ui.activeTabId)
                    },
                )
            }
            if (!activeState.isVolumesPlace) {
                HorizontalDivider()
                Text(
                    text = "视图",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                ViewMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(mode.label) },
                        onClick = { viewModel.setViewMode(activePaneId, mode) },
                        trailingIcon = {
                            if (activeState.viewMode == mode) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arke_check),
                                    contentDescription = null,
                                    tint = c.signal,
                                )
                            }
                        },
                    )
                }
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("显示隐藏文件") },
                onClick = { viewModel.toggleHidden() },
                trailingIcon = {
                    if (ui.showHidden) Icon(painterResource(R.drawable.ic_arke_check), contentDescription = null, tint = c.signal)
                },
            )
            HorizontalDivider()
            Text(
                text = if (activeState.sortOrder.mixed) "排序（文件夹与文件一起）" else "排序（文件夹在前）",
                style = MaterialTheme.typography.labelSmall,
                color = c.muted,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            SortColumn.entries.forEach { column ->
                val active = activeState.sortOrder.column == column
                DropdownMenuItem(
                    text = { Text(column.label) },
                    onClick = { viewModel.setSortColumn(activePaneId, column) },
                    trailingIcon = {
                        if (active) {
                            Text(
                                text = if (activeState.sortOrder.ascending) "↑" else "↓",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.signal,
                            )
                        }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("文件夹与文件一起排序") },
                onClick = { viewModel.toggleMixedSort(activePaneId) },
                trailingIcon = {
                    if (activeState.sortOrder.mixed) {
                        Icon(painterResource(R.drawable.ic_arke_check), contentDescription = null, tint = c.signal)
                    }
                },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("暂存架") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_layers), contentDescription = null, tint = c.ink) },
                trailingIcon = {
                    val count = ui.shelf.size
                    if (count > 0) {
                        Text(
                            text = "$count 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.signal,
                        )
                    }
                },
                onClick = {
                    onDismiss()
                    onOpenShelf()
                },
            )
            DropdownMenuItem(
                text = { Text("任务") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_clock), contentDescription = null, tint = c.ink) },
                trailingIcon = {
                    if (activeTaskCount > 0) {
                        Text(
                            text = "$activeTaskCount 进行中",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.signal,
                        )
                    }
                },
                onClick = {
                    onDismiss()
                    onOpenTasks()
                },
            )
            DropdownMenuItem(
                text = { Text("回收站") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_trash), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    onOpenTrash()
                },
            )
            DropdownMenuItem(
                text = { Text("设置") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_settings), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
            )
        }
    }
}
