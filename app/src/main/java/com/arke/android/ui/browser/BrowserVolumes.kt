package com.arke.android.ui.browser

import com.arke.android.core.storage.AllFilesAccess
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.Place
import com.arke.android.core.storage.VolumeChange
import com.arke.android.core.storage.isPathUnder
import com.arke.android.core.storage.pruneStack
import com.arke.android.core.storage.pruneVolumeFromStack
import kotlinx.coroutines.flow.update

/**
 * 从系统设置页或权限弹窗回来时重新检查授权状态。
 * 授权：按新的卷列表重启索引；被收回：把停留受保护卷上的栏退回「存储位置」、清掉失效剪贴板与预览，并提示。
 */
internal fun BrowserViewModel.refreshPermission() {
    val granted = AllFilesAccess.isGranted(getApplication())
    if (granted == _state.value.permissionGranted) return
    _state.update { it.copy(permissionGranted = granted) }
    if (granted) {
        ensureIndex()
        refreshVolumePlaces()
    } else {
        onPermissionRevoked()
    }
}

/** 「所有文件访问」权限被收回（系统自动回收或用户在设置里关闭）：退出受保护卷并收敛剪贴板 / 预览。 */
internal fun BrowserViewModel.onPermissionRevoked() {
    var moved = 0
    for (paneId in panes.keys.toList()) {
        val rt = panes[paneId] ?: continue
        val top = rt.backStack.lastOrNull()
        val before = rt.backStack.toList()
        val after = pruneStack(before) { repo.needsAllFilesAccess(it) }
        if (after !== before) {
            rt.backStack.clear()
            rt.backStack.addAll(after)
        }
        if (repo.needsAllFilesAccess(top)) {
            clearSearchState(paneId)
            refresh(paneId)
            moved++
        }
    }
    val clip = _state.value.clipboard
    val clearedClipboard = clip != null && clip.entries.any { repo.needsAllFilesAccess(it.node) }
    if (clearedClipboard) _state.update { it.copy(clipboard = null) }
    _systemEvents.trySend(SystemUiEvent.PermissionRevoked)
    ensureIndex()
    val text = buildString {
        append("「所有文件访问」权限已被收回")
        if (moved > 0) append("，已返回存储位置")
        if (clearedClipboard) append("，剪贴板已清空")
    }
    _state.update { it.copy(message = text, canUndo = false) }
    saveSession()
}

// ───────────── SD 卡 / U 盘热插拔 ─────────────

/**
 * 可移除卷挂载状态变化：
 *  - 挂载：刷新正在显示「存储位置」的栏，让新卷出现；已授权时按新的卷列表重启索引。
 *  - 移除：停留在该卷上的栏沿位置栈退回卷外最近的位置（没有就回「存储位置」），
 *    显示位置页的栏刷新以去掉该卷；通知根界面关闭该卷上的预览；已授权时重启索引。
 */
internal fun BrowserViewModel.onVolumesChanged(changes: List<VolumeChange>) {
    val notes = mutableListOf<String>()
    var indexDirty = false
    for (change in changes) {
        when (change) {
            is VolumeChange.Mounted -> {
                notes += "已挂载「${change.volume.label}」"
                refreshVolumePlaces()
                indexDirty = true
            }

            is VolumeChange.Unmounted -> {
                val root = change.volume.path
                var left = 0
                for (paneId in panes.keys.toList()) {
                    val rt = panes[paneId] ?: continue
                    val top = rt.backStack.lastOrNull()
                    val before = rt.backStack.toList()
                    val after = pruneVolumeFromStack(before, root)
                    if (after !== before) {
                        rt.backStack.clear()
                        rt.backStack.addAll(after)
                    }
                    if (onVolume(top, root)) {
                        clearSearchState(paneId)
                        refresh(paneId)
                        left++
                    } else if (top == Place.Volumes) {
                        refresh(paneId)
                    }
                }
                notes += if (left > 0) {
                    "「${change.volume.label}」已移除，已退回上一位置"
                } else {
                    "「${change.volume.label}」已移除"
                }
                _systemEvents.trySend(SystemUiEvent.VolumeDetached(root, change.volume.label))
                indexDirty = true
            }
        }
    }
    if (indexDirty && _state.value.permissionGranted) ensureIndex()
    if (notes.isNotEmpty()) {
        _state.update { it.copy(message = notes.joinToString("；"), canUndo = false) }
    }
}

/** 所有当前停在「存储位置」页的栏都刷新一次（卷增删后页面内容变化）。 */
internal fun BrowserViewModel.refreshVolumePlaces() {
    panes.entries
        .filter { it.value.backStack.lastOrNull() == Place.Volumes }
        .forEach { refresh(it.key) }
}

internal fun BrowserViewModel.onVolume(place: Place?, root: String): Boolean {
    val node = (place as? Place.Folder)?.node as? LocalNode ?: return false
    return isPathUnder(node.file.absolutePath, root)
}
