package com.arke.android.ui.browser

import com.arke.android.core.prefs.SavedPane
import com.arke.android.core.prefs.SavedPlace
import com.arke.android.core.prefs.SavedSession
import com.arke.android.core.prefs.SavedTab
import com.arke.android.core.storage.Place
import kotlinx.coroutines.flow.update

/** 会话里每个栏最多记住多少条选中项。 */
private const val SESSION_MAX_SELECTED = 500

// ───────────── 会话恢复 ─────────────

/**
 * 进程被系统回收后重新打开时恢复上次的标签页 / 位置栈 / 选中项 / 双栏与隐藏文件开关。
 * 已不存在的目录（被删除、卷已拔出、权限被收回）会从位置栈里跳过；全部失效则退回「存储位置」。
 * 只马上加载当前标签页可见的栏，其余标签页切过去时再列目录。
 */
internal fun BrowserViewModel.restoreSession(saved: SavedSession): Boolean {
    // 隐藏文件开关以设置为准；旧版本只存在会话里，首次升级时迁移一次。
    val hidden = saved.showHidden || settings.showHidden
    if (hidden != settings.showHidden) settings.showHidden = hidden
    _state.update { it.copy(showHidden = hidden) }
    val built = mutableListOf<TabData>()
    val paneActive = mutableMapOf<Int, Int>()
    val selections = mutableMapOf<Int, Set<String>>()
    for (savedTab in saved.tabs) {
        val paneIds = mutableListOf<Int>()
        for (savedPane in savedTab.panes) {
            val rt = createPane()
            paneIds += rt.id
            val permission = _state.value.permissionGranted
            val stack = savedPane.stack.mapNotNull { place ->
                when (place) {
                    SavedPlace.Volumes -> Place.Volumes
                    is SavedPlace.Folder -> {
                        val folder = repo.resolveRef(place.ref)
                        // 未授权时跳过需要「所有文件访问」的位置，避免恢复到读不了的目录
                        if (folder != null && !permission && repo.needsAllFilesAccess(folder)) null else folder
                    }
                }
            }.ifEmpty { listOf(Place.Volumes) }
            rt.backStack.clear()
            stack.forEach { rt.backStack.addLast(it) }
            val top = rt.backStack.last()
            rt.state.value = PaneUiState(
                placeName = top.displayName,
                placePath = top.pathLabel,
                isVolumesPlace = top is Place.Volumes,
                loading = true,
                canGoUp = rt.backStack.size > 1,
            )
            if (savedPane.selectedKeys.isNotEmpty()) selections[rt.id] = savedPane.selectedKeys
        }
        if (paneIds.isEmpty()) continue
        val tab = TabData(nextTabId++, paneIds)
        built += tab
        paneActive[tab.id] = paneIds[savedTab.activePane.coerceIn(0, paneIds.lastIndex)]
    }
    if (built.isEmpty()) return false
    tabs += built
    activePanePerTab += paneActive
    val activeTab = built[saved.activeTab.coerceIn(0, built.lastIndex)]
    val dual = saved.dualMode && activeTab.paneIds.size >= 2
    val activePane = if (dual) {
        paneActive[activeTab.id] ?: activeTab.paneIds.first()
    } else {
        activeTab.paneIds.first()
    }
    _state.update {
        it.copy(
            tabs = tabs.map { t -> TabInfo(t.id, t.paneIds.toList(), panes[t.paneIds.first()]?.state?.value?.placeName ?: "存储位置") },
            activeTabId = activeTab.id,
            activePaneId = activePane,
            dualMode = dual,
        )
    }
    pendingSelections += selections
    val visible = if (dual) activeTab.paneIds.take(2) else activeTab.paneIds.take(1)
    visible.forEach { refresh(it) }
    return true
}

/** 把当前标签页 / 每栏位置栈 / 选中项 / 双栏与隐藏文件开关写入会话存储。 */
internal fun BrowserViewModel.saveSession() {
    val snapshotTabs = tabs.map { tab ->
        val panesSnapshot = tab.paneIds.take(2).map { paneId ->
            val rt = panes[paneId]
            if (rt == null) {
                SavedPane()
            } else {
                val stack = rt.backStack.map { place ->
                    when (place) {
                        is Place.Volumes -> SavedPlace.Volumes
                        is Place.Folder -> SavedPlace.Folder(repo.refOf(place))
                    }
                }
                val selected = (pendingSelections[paneId] ?: rt.state.value.selectedKeys)
                    .take(SESSION_MAX_SELECTED)
                    .toSet()
                SavedPane(stack.ifEmpty { listOf(SavedPlace.Volumes) }, selected)
            }
        }
        val activeIndex = tab.paneIds.indexOf(activePanePerTab[tab.id]).coerceAtLeast(0)
        SavedTab(panesSnapshot.ifEmpty { listOf(SavedPane()) }, activeIndex)
    }
    if (snapshotTabs.isEmpty()) return
    val activeTab = tabs.indexOfFirst { it.id == _state.value.activeTabId }.coerceIn(0, snapshotTabs.lastIndex)
    sessionStore.save(
        SavedSession(
            tabs = snapshotTabs,
            activeTab = activeTab,
            dualMode = _state.value.dualMode,
            showHidden = _state.value.showHidden,
        ),
    )
}

/** 会话恢复出来但还没列过目录的栏（非当前标签页），切到它时再加载。 */
internal fun BrowserViewModel.ensurePaneLoaded(paneId: Int) {
    val rt = panes[paneId] ?: return
    if (!rt.loaded) refresh(paneId)
}

internal fun BrowserViewModel.ensureVisibleLoaded(tabId: Int) {
    val tab = tabs.firstOrNull { it.id == tabId } ?: return
    val ids = if (_state.value.dualMode) tab.paneIds.take(2) else tab.paneIds.take(1)
    ids.forEach { ensurePaneLoaded(it) }
}
