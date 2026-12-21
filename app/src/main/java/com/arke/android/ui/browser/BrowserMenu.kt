package com.arke.android.ui.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.files.SortColumn
import com.arke.android.core.prefs.ViewMode
import com.arke.android.ui.theme.Arke

/**
 * 顶栏右上角「更多」菜单：标签页、新建、打开授权文件夹、跳转路径、书签、双栏、视图、排序、
 * 隐藏文件、全盘索引、任务、回收站、设置与关于。动作通过回调交回界面层处理。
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
    onOpenTree: () -> Unit,
    onJump: () -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenRemotes: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val c = Arke.colors
    Box {
        IconButton(onClick = onOpen) {
            Icon(painterResource(R.drawable.ic_arke_more), contentDescription = "更多", tint = c.ink)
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
                text = { Text("打开授权文件夹…") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_folder), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    onOpenTree()
                },
            )
            DropdownMenuItem(
                text = { Text("跳转路径…") },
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
            }
            DropdownMenuItem(
                text = { Text("书签与最近…") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_pin), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    onOpenPlaces()
                },
            )
            DropdownMenuItem(
                text = { Text("网络位置…") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_f_link_l), contentDescription = null, tint = c.ink) },
                onClick = {
                    onDismiss()
                    onOpenRemotes()
                },
            )
            if (!activeState.isVolumesPlace) {
                DropdownMenuItem(
                    text = { Text("添加书签") },
                    onClick = {
                        onDismiss()
                        viewModel.addBookmarkCurrent(activePaneId)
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
            HorizontalDivider()
            if (!activeState.isVolumesPlace) {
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
                HorizontalDivider()
            }
            DropdownMenuItem(
                text = { Text("显示隐藏文件") },
                onClick = { viewModel.toggleHidden() },
                trailingIcon = {
                    if (ui.showHidden) Icon(painterResource(R.drawable.ic_arke_check), contentDescription = null, tint = c.signal)
                },
            )
            DropdownMenuItem(
                text = { Text("重建全盘索引") },
                onClick = {
                    onDismiss()
                    viewModel.rebuildIndex()
                },
                trailingIcon = {
                    if (ui.indexCount > 0) {
                        Text(
                            text = "${ui.indexCount} 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.muted,
                        )
                    }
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
                    if (activeState.sortOrder.mixed) Icon(painterResource(R.drawable.ic_arke_check), contentDescription = null, tint = c.signal)
                },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("任务") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_arke_clock), contentDescription = null, tint = c.ink) },
                trailingIcon = {
                    val activeCount = activeTaskCount
                    if (activeCount > 0) {
                        Text(
                            text = "$activeCount 进行中",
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
            DropdownMenuItem(
                text = { Text("关于") },
                onClick = {
                    onDismiss()
                    onOpenAbout()
                },
            )
        }
    }
}
