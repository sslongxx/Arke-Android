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
 * 顶栏右上角「更多」菜单：只放与当前文件夹相关的常用动作（新建、跳转、视图、排序）与
 * 任务 / 回收站 / 设置入口。显示隐藏文件、索引重建、授权文件夹、网络位置管理与关于等
 * 低频选项收进设置页，避免菜单过长。
 */
@Composable
internal fun BrowserOverflowMenu(
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    viewModel: BrowserViewModel,
    activeState: PaneUiState,
    activePaneId: Int,
    activeTaskCount: Int,
    onNewFolder: () -> Unit,
    onJump: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val c = Arke.colors
    Box {
        IconButton(onClick = onOpen) {
            Icon(painterResource(R.drawable.ic_arke_more), contentDescription = "更多", tint = c.ink)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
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
