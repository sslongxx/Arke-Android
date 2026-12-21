package com.arke.android.ui.browser

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arke.android.core.storage.AllFilesAccess
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.storage.ConflictDecision
import com.arke.android.core.storage.Entry
import com.arke.android.core.files.FileInspect
import com.arke.android.core.files.FileKind
import com.arke.android.core.files.FileNames
import com.arke.android.core.files.fileKindOf
import com.arke.android.core.intent.FolderShortcut
import com.arke.android.core.intent.ReceiveStore
import com.arke.android.core.index.IndexWork
import com.arke.android.core.intent.SystemRequest
import com.arke.android.core.prefs.FolderPrefsStore
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.NodeIo
import com.arke.android.core.storage.PasteCreated
import com.arke.android.core.storage.Place
import com.arke.android.core.prefs.PlaceRef
import com.arke.android.core.prefs.PlacesStore
import com.arke.android.core.prefs.SavedPane
import com.arke.android.core.prefs.SavedPlace
import com.arke.android.core.prefs.SavedSession
import com.arke.android.core.prefs.SavedTab
import com.arke.android.core.prefs.SessionStore
import com.arke.android.core.files.RenamePlan
import com.arke.android.core.storage.SafNode
import com.arke.android.core.files.SortColumn
import com.arke.android.core.files.SortOrder
import com.arke.android.core.storage.StorageNode
import com.arke.android.core.storage.StorageRepository
import com.arke.android.core.storage.StorageWatcher
import com.arke.android.core.storage.VolumeChange
import com.arke.android.core.storage.isPathUnder
import com.arke.android.core.storage.pruneStack
import com.arke.android.core.storage.pruneVolumeFromStack
import com.arke.android.core.media.Thumbnails
import com.arke.android.core.prefs.ViewMode
import com.arke.android.core.files.ZipCreator
import com.arke.android.core.files.filterEntries
import com.arke.android.core.task.TaskFinished
import com.arke.android.core.task.TaskKind
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskOperations
import com.arke.android.core.task.TaskResult
import com.arke.android.core.task.TaskSpec
import com.arke.android.core.task.TaskStatus
import com.arke.android.core.task.UndoOp
import com.arke.android.nativebridge.ArkeNative
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 待粘贴的剪贴板：一批被复制或标记移动的项；[id] 用来让异步完成的任务只清理自己那一批。 */
data class Clipboard(
    val entries: List<Entry>,
    val move: Boolean,
    val id: Long = System.nanoTime(),
)

/** 长操作进行中的弹窗内容；[progress] 为 null 时进度条不确定。 */
data class BusyState(val title: String, val detail: String? = null, val progress: Float? = null)

/** 递归搜索的一条结果：`entry` 可以直接打开/预览，`relativePath` 是展示给用户的位置文字。 */
data class SearchResultItem(
    val entry: Entry,
    val relativePath: String,
    val snippet: String? = null,
)

/** 一个浏览栏的状态：每个标签页有 1 或 2 个栏，各栏独立路径、视图、选中与搜索。 */
data class PaneUiState(
    val placeName: String = "存储位置",
    val placePath: String = "",
    val isVolumesPlace: Boolean = true,
    val entries: List<Entry> = emptyList(),
    /** 当前实际显示的列表：未筛选时等于 [entries]，筛选时是命中项。 */
    val visibleEntries: List<Entry> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val canGoUp: Boolean = false,
    val sortOrder: SortOrder = SortOrder(),
    /** 当前文件夹的浏览方式：列表 / 网格 / 照片；每个文件夹单独记住。 */
    val viewMode: ViewMode = ViewMode.LIST,
    val selectedKeys: Set<String> = emptySet(),
    // ── 搜索 / 筛选 ──
    val searchOpen: Boolean = false,
    val query: String = "",
    /** 是否搜索子文件夹；关闭时只在当前目录筛选。 */
    val recursive: Boolean = false,
    /** 全盘索引搜索：跨内部存储 / SD 卡即输即搜，此时 [recursive] 不生效。 */
    val searchGlobal: Boolean = false,
    /** 当前目录筛选里「只按字母顺序/拼音近似匹配」的条数。 */
    val similarCount: Int = 0,
    val searchHits: List<SearchResultItem> = emptyList(),
    val searchRunning: Boolean = false,
    val searchScanned: Long = 0,
    val searchMatched: Int = 0,
    val searchErrors: Int = 0,
    val searchTruncated: Boolean = false,
    /** 递归搜索走的是 SAF 目录（Kotlin 遍历 + 内核匹配），不支持 content: 内容搜索。 */
    val searchFromSaf: Boolean = false,
)

/** 标签页信息；[paneIds] 至少一个，双栏模式下可见两个。 */
data class TabInfo(
    val id: Int,
    val paneIds: List<Int>,
    val title: String,
)

data class BrowserUiState(
    val permissionGranted: Boolean = false,
    val showHidden: Boolean = false,
    val nativeVersion: String = "",
    val clipboard: Clipboard? = null,
    val busy: BusyState? = null,
    val message: String? = null,
    /** 当前提示是否附带「撤销」操作。 */
    val canUndo: Boolean = false,
    // ── 全盘索引状态 ──
    val indexReady: Boolean = false,
    val indexCount: Int = 0,
    val indexScanning: Boolean = false,
    val indexScanned: Long = 0,
    val indexLive: Boolean = false,
    /** 监听器覆盖不全（如系统 inotify 上限用尽），部分文件夹的变化要手动重建索引才能看到。 */
    val indexPartial: Boolean = false,
    val indexRootsLabel: String = "",
    // ── 标签页 / 双栏 ──
    val tabs: List<TabInfo> = emptyList(),
    val activeTabId: Int = 0,
    val activePaneId: Int = 0,
    val dualMode: Boolean = false,
    // ── 书签 / 最近 / 搜索历史 ──
    val bookmarks: List<PlaceRef> = emptyList(),
    val recents: List<PlaceRef> = emptyList(),
    val searchHistory: List<String> = emptyList(),
)

/** 系统入口（外部分享、用 Arke 打开、桌面快捷方式）与存储卷变化触发的界面动作，由根界面消费。 */
sealed interface SystemUiEvent {
    data class ShowFolder(val path: String) : SystemUiEvent
    data class ShowPreview(val entry: Entry) : SystemUiEvent
    /** 可移除卷被移除：根界面用它关闭正在预览该卷文件的预览页。 */
    data class VolumeDetached(val rootPath: String, val label: String) : SystemUiEvent
    /** 「所有文件访问」权限被收回：根界面用它关闭受保护卷上的预览页。 */
    data object PermissionRevoked : SystemUiEvent
}

/** 一个栏的运行时：位置栈、状态流与各类后台任务。 */
private class PaneRuntime(val id: Int) {
    val backStack = ArrayDeque<Place>()
    val state = MutableStateFlow(PaneUiState())
    val flow: StateFlow<PaneUiState> = state.asStateFlow()
    var listJob: Job? = null
    /** 是否已经为当前位置发起过列目录（会话恢复出来的非当前标签页懒加载用）。 */
    var loaded = false
    var filterJob: Job? = null
    var searchJob: Job? = null
    var globalJob: Job? = null
    var nativeSearchActive = false
    var nativeSearchRoot: String? = null
    var nativeSearchHidden: Boolean? = null
}

private data class TabData(val id: Int, val paneIds: MutableList<Int>)

/**
 * 浏览器状态机：多标签页 + 双栏 + 每栏独立的位置栈/列目录/多选/搜索，外加文件操作、
 * 书签与最近位置。排序与匹配规则来自 arke-core（通过 [ArkeNative]），目录模型仍是统一的 [StorageNode]。
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = StorageRepository(application.applicationContext)
    private val folderPrefs = FolderPrefsStore(application.applicationContext)
    private val placesStore = PlacesStore(application.applicationContext)
    private val settings = AppSettings(application.applicationContext)
    private val sessionStore = SessionStore(application.applicationContext)

    private val panes = LinkedHashMap<Int, PaneRuntime>()
    private val tabs = mutableListOf<TabData>()
    private val activePanePerTab = mutableMapOf<Int, Int>()
    private var nextPaneId = 1
    private var nextTabId = 1
    /** 会话恢复后等待列表返回时套用的选中项（节点 key）。 */
    private val pendingSelections = mutableMapOf<Int, Set<String>>()

    private var busyJob: Job? = null
    /** 最近一次可撤销的操作（提示条上点「撤销」时执行）。 */
    @Volatile
    private var lastUndo: UndoOp? = null
    private val taskManager = TaskManager.get(application.applicationContext)
    private val storageWatcher = StorageWatcher(application.applicationContext) { changes ->
        onVolumesChanged(changes)
    }
    /** 系统入口的界面事件：Channel 会缓存到根界面开始收集为止（冷启动时 Intent 先于组合到达）。 */
    private val _systemEvents = Channel<SystemUiEvent>(Channel.BUFFERED)
    val systemEvents = _systemEvents.receiveAsFlow()
    /** 原生递归搜索是全进程共享的，记住当前哪个栏在用。 */
    @Volatile
    private var nativeSearchPane: Int? = null

    private val _state = MutableStateFlow(
        BrowserUiState(
            permissionGranted = AllFilesAccess.isGranted(application),
            nativeVersion = ArkeNative.version(),
            bookmarks = placesStore.bookmarks,
            recents = placesStore.recents,
            searchHistory = settings.recentQueries(),
        ),
    )
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    init {
        Thumbnails.init(application.applicationContext)
        seedSamples(repo.appHome())
        val restored = sessionStore.load()?.let { restoreSession(it) } ?: false
        if (!restored) {
            val first = createPane()
            val tab = TabData(nextTabId++, mutableListOf(first.id))
            tabs += tab
            activePanePerTab[tab.id] = first.id
            _state.update {
                it.copy(
                    tabs = tabs.map { t -> TabInfo(t.id, t.paneIds.toList(), panes[t.paneIds.first()]?.state?.value?.placeName ?: "存储位置") },
                    activeTabId = tab.id,
                    activePaneId = first.id,
                )
            }
            refresh(first.id)
        }
        ensureIndex()
        startIndexPolling()
        storageWatcher.start()
        viewModelScope.launch {
            taskManager.events.collect { event -> onTaskFinished(event) }
        }
    }

    override fun onCleared() {
        storageWatcher.stop()
        super.onCleared()
    }

    /** 首次启动时放一份示例 Markdown，用来验证 Rust 预览管线。 */
    private fun seedSamples(root: File) {
        if (root.listFiles()?.isNotEmpty() == true) return
        runCatching {
            val app = getApplication<Application>()
            val bytes = app.assets.open("samples/欢迎使用.md").use { it.readBytes() }
            File(root, "欢迎使用.md").writeBytes(bytes)
        }
    }

    // ───────────── 会话恢复 ─────────────

    /**
     * 进程被系统回收后重新打开时恢复上次的标签页 / 位置栈 / 选中项 / 双栏与隐藏文件开关。
     * 已不存在的目录（被删除、卷已拔出、权限被收回）会从位置栈里跳过；全部失效则退回「存储位置」。
     * 只马上加载当前标签页可见的栏，其余标签页切过去时再列目录。
     */
    private fun restoreSession(saved: SavedSession): Boolean {
        _state.update { it.copy(showHidden = saved.showHidden) }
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
    fun saveSession() {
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
    private fun ensurePaneLoaded(paneId: Int) {
        val rt = panes[paneId] ?: return
        if (!rt.loaded) refresh(paneId)
    }

    private fun ensureVisibleLoaded(tabId: Int) {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        val ids = if (_state.value.dualMode) tab.paneIds.take(2) else tab.paneIds.take(1)
        ids.forEach { ensurePaneLoaded(it) }
    }

    // ───────────── 栏 / 标签页 / 双栏 ─────────────

    fun activePaneId(): Int = _state.value.activePaneId

    fun paneFlow(paneId: Int): StateFlow<PaneUiState> =
        (panes[paneId] ?: panes.values.first()).flow

    private fun pane(paneId: Int): PaneRuntime =
        panes[paneId] ?: panes.values.first()

    private fun createPane(): PaneRuntime {
        val rt = PaneRuntime(nextPaneId++)
        rt.backStack.addLast(Place.Volumes)
        panes[rt.id] = rt
        return rt
    }

    private fun paneMeta(rt: PaneRuntime): String = rt.state.value.placeName

    /** 把当前标签页列表同步到全局界面状态（有变化才写，避免无谓重组）。 */
    private fun publishTabs() {
        val list = tabs.map { TabInfo(it.id, it.paneIds.toList(), panes[it.paneIds.first()]?.state?.value?.placeName ?: "存储位置") }
        _state.update { if (it.tabs == list) it else it.copy(tabs = list) }
    }

    fun selectTab(tabId: Int) {
        if (_state.value.activeTabId == tabId) return
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        val remembered = activePanePerTab[tabId]
        val paneId = remembered?.takeIf { id -> id in tab.paneIds } ?: tab.paneIds.first()
        _state.update { it.copy(activeTabId = tabId, activePaneId = paneId) }
        activePanePerTab[tabId] = paneId
        if (_state.value.dualMode) ensureDualForActiveTab()
        ensureVisibleLoaded(tabId)
        publishTabs()
        saveSession()
    }

    /** 新建标签页：在「存储位置」打开一个空标签；双栏模式下自动补出第二栏。 */
    fun addTab() {
        val rt = createPane()
        val tab = TabData(nextTabId++, mutableListOf(rt.id))
        tabs += tab
        activePanePerTab[tab.id] = rt.id
        _state.update {
            it.copy(
                tabs = tabs.map { t -> TabInfo(t.id, t.paneIds.toList(), panes[t.paneIds.first()]?.state?.value?.placeName ?: "存储位置") },
                activeTabId = tab.id,
                activePaneId = rt.id,
            )
        }
        refresh(rt.id)
        if (_state.value.dualMode) ensureDualForActiveTab()
        publishTabs()
        saveSession()
    }

    fun closeTab(tabId: Int) {
        val index = tabs.indexOfFirst { it.id == tabId }
        if (index < 0) return
        val closing = tabs[index]
        if (tabs.size == 1) {
            // 只剩一个标签时不关闭，而是回到「存储位置」
            val rt = panes[closing.paneIds.first()] ?: return
            clearSearchState(rt.id)
            rt.backStack.clear()
            rt.backStack.addLast(Place.Volumes)
            _state.update { it.copy(activeTabId = closing.id, activePaneId = rt.id) }
            activePanePerTab[closing.id] = rt.id
            refresh(rt.id)
            publishTabs()
            return
        }
        closing.paneIds.forEach { id ->
            panes.remove(id)?.let { stopPaneJobs(it) }
        }
        activePanePerTab.remove(tabId)
        tabs.removeAt(index)
        if (_state.value.activeTabId == tabId) {
            val next = tabs[minOf(index, tabs.size - 1)]
            if (_state.value.dualMode) ensureDualForActiveTab(next.id)
            val paneId = activePanePerTab[next.id]?.takeIf { it in next.paneIds } ?: next.paneIds.first()
            _state.update { it.copy(activeTabId = next.id, activePaneId = paneId) }
            activePanePerTab[next.id] = paneId
        }
        publishTabs()
        ensureVisibleLoaded(_state.value.activeTabId)
        saveSession()
    }

    fun selectPane(paneId: Int) {
        if (!panes.containsKey(paneId)) return
        val tab = tabs.firstOrNull { paneId in it.paneIds } ?: return
        if (_state.value.activePaneId == paneId && _state.value.activeTabId == tab.id) return
        _state.update { it.copy(activePaneId = paneId, activeTabId = tab.id) }
        activePanePerTab[tab.id] = paneId
        ensurePaneLoaded(paneId)
        saveSession()
    }

    fun setDualMode(enabled: Boolean) {
        if (_state.value.dualMode == enabled) return
        if (enabled) ensureDualForActiveTab(_state.value.activeTabId)
        if (!enabled) {
            val tab = tabs.firstOrNull { it.id == _state.value.activeTabId }
            val first = tab?.paneIds?.firstOrNull()
            if (first != null) {
                _state.update { it.copy(dualMode = false, activePaneId = first) }
                activePanePerTab[tab.id] = first
            } else {
                _state.update { it.copy(dualMode = false) }
            }
        } else {
            _state.update { it.copy(dualMode = true) }
        }
        if (enabled) ensureVisibleLoaded(_state.value.activeTabId)
        publishTabs()
        saveSession()
    }

    private fun ensureDualForActiveTab(tabId: Int = _state.value.activeTabId) {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.paneIds.size >= 2) return
        val rt = createPane()
        tab.paneIds.add(rt.id)
        refresh(rt.id)
        publishTabs()
    }

    /** 同一标签页里的另一栏（双栏模式下的复制/移动目标）。 */
    fun otherPaneOf(paneId: Int): Int? {
        val tab = tabs.firstOrNull { paneId in it.paneIds } ?: return null
        return tab.paneIds.firstOrNull { it != paneId }
    }

    private fun otherPaneOrNull(): Int? {
        val active = activePaneId()
        val tab = tabs.firstOrNull { active in it.paneIds } ?: return null
        return tab.paneIds.firstOrNull { it != active }
    }

    private fun currentFolder(paneId: Int = activePaneId()): Place.Folder? =
        panes[paneId]?.backStack?.lastOrNull() as? Place.Folder

    fun selectedEntriesFor(paneId: Int): List<Entry> {
        val s = pane(paneId).state.value
        return s.visibleEntries.filter { !it.requiresAllFilesAccess && it.node.key in s.selectedKeys }
    }

    fun selectedEntries(): List<Entry> = selectedEntriesFor(activePaneId())

    /**
     * 从系统设置页或权限弹窗回来时重新检查授权状态。
     * 授权：按新的卷列表重启索引；被收回：把停留受保护卷上的栏退回「存储位置」、清掉失效剪贴板与预览，并提示。
     */
    fun refreshPermission() {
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
    private fun onPermissionRevoked() {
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

    // ───────────── 位置导航 ─────────────

    fun openTree(uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        // 有的提供方只给只读授权：优先要读写，失败再退到只读，保证重启后仍能浏览
        runCatching {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }.onFailure {
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        val place = repo.openTree(uri) ?: return
        val paneId = activePaneId()
        clearSearchState(paneId)
        pane(paneId).backStack.addLast(place)
        refresh(paneId)
    }

    fun enter(paneId: Int, entry: Entry) {
        val rt = pane(paneId)
        val current = rt.backStack.lastOrNull() ?: return
        if (entry.requiresAllFilesAccess && !AllFilesAccess.isGranted(getApplication())) return
        val next = repo.enter(current, entry) ?: return
        clearSearchState(paneId)
        rt.backStack.addLast(next)
        refresh(paneId)
    }

    fun goUp(paneId: Int = activePaneId()) {
        val rt = pane(paneId)
        if (rt.backStack.size <= 1) return
        clearSearchState(paneId)
        rt.backStack.removeLast()
        refresh(paneId)
    }

    /** 回到「存储位置」页。 */
    fun goHome(paneId: Int = activePaneId()) {
        val rt = pane(paneId)
        if (rt.backStack.size == 1 && rt.backStack.lastOrNull() is Place.Volumes) return
        clearSearchState(paneId)
        rt.backStack.clear()
        rt.backStack.addLast(Place.Volumes)
        refresh(paneId)
    }

    /** 跳到指定文件夹：从卷根一路建好上级链，返回键可以自然逐级向上。 */
    fun jumpTo(paneId: Int, place: Place.Folder) {
        val rt = pane(paneId)
        clearSearchState(paneId)
        rt.backStack.clear()
        repo.chainTo(place).forEach { rt.backStack.addLast(it) }
        refresh(paneId)
    }

    /** 输入路径跳转：支持绝对路径、卷名路径（内部存储/…）、相对当前目录的路径。 */
    suspend fun jumpToPath(paneId: Int, input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return "请输入要跳转的路径"
        val place = withContext(Dispatchers.IO) { repo.resolvePathInput(text, currentFolder(paneId)) }
            ?: return "找不到这个文件夹：$text"
        jumpTo(paneId, place)
        return null
    }

    fun toggleHidden() {
        _state.update { it.copy(showHidden = !it.showHidden) }
        panes.keys.toList().forEach { refresh(it) }
    }

    // ───────────── 书签 / 最近 ─────────────

    fun addBookmarkCurrent(paneId: Int = activePaneId()) {
        val place = currentFolder(paneId)
        if (place == null) {
            _state.update { it.copy(message = "请先进入一个文件夹再添加书签", canUndo = false) }
            return
        }
        addBookmark(repo.refOf(place))
    }

    fun addBookmark(ref: PlaceRef) {
        val added = placesStore.addBookmark(ref)
        _state.update {
            it.copy(
                bookmarks = placesStore.bookmarks,
                message = if (added) "已添加书签「${ref.label}」" else "「${ref.label}」已在书签中",
                canUndo = false,
            )
        }
    }

    fun removeBookmark(key: String) {
        placesStore.removeBookmark(key)
        _state.update { it.copy(bookmarks = placesStore.bookmarks) }
    }

    fun openRef(paneId: Int, ref: PlaceRef) {
        viewModelScope.launch {
            val place = withContext(Dispatchers.IO) { repo.resolveRef(ref) }
            if (place == null) {
                _state.update {
                    it.copy(message = "找不到「${ref.label}」：位置已不存在或授权已失效", canUndo = false)
                }
            } else {
                jumpTo(paneId, place)
            }
        }
    }

    fun clearRecents() {
        placesStore.clearRecents()
        _state.update { it.copy(recents = emptyList()) }
    }

    fun describeRef(ref: PlaceRef): String =
        if (ref.treeUri != null) "SAF 授权文件夹" else repo.displayLocation(ref.path)

    // ───────────── 排序（arke-core SortSpec） ─────────────

    /** 点列名：同一列翻转方向，换列用该列默认方向，然后重新列目录。 */
    fun setSortColumn(paneId: Int, column: SortColumn) {
        val rt = pane(paneId)
        rt.state.update { it.copy(sortOrder = it.sortOrder.toggled(column)) }
        saveCurrentPrefs(paneId)
        refresh(paneId)
    }

    /** 文件夹与文件一起排 / 文件夹单独成块。 */
    fun toggleMixedSort(paneId: Int = activePaneId()) {
        val rt = pane(paneId)
        rt.state.update { it.copy(sortOrder = it.sortOrder.copy(mixed = !it.sortOrder.mixed)) }
        saveCurrentPrefs(paneId)
        refresh(paneId)
    }

    // ───────────── 视图（列表 / 网格 / 照片，每文件夹记忆） ─────────────

    fun setViewMode(paneId: Int, mode: ViewMode) {
        val rt = pane(paneId)
        if (rt.state.value.viewMode == mode) return
        rt.state.update { it.copy(viewMode = mode) }
        saveCurrentPrefs(paneId)
    }

    /** 顶栏按钮：列表 ⇄ 网格；照片视图下点它回到列表。 */
    fun toggleViewMode(paneId: Int = activePaneId()) {
        val next = if (pane(paneId).state.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        setViewMode(paneId, next)
    }

    /** 把当前文件夹的视图与排序记下来；「存储位置」页记成默认设置。 */
    private fun saveCurrentPrefs(paneId: Int) {
        val s = pane(paneId).state.value
        val node = if (s.isVolumesPlace) null else currentFolder(paneId)?.node
        folderPrefs.saveFor(node, s.viewMode, s.sortOrder)
    }

    // ───────────── 搜索与筛选 ─────────────

    fun openSearch(paneId: Int = activePaneId()) {
        val rt = pane(paneId)
        if (rt.state.value.searchOpen) return
        // 在「存储位置」页打开搜索时默认全盘搜；在文件夹里默认只筛选当前目录。
        val global = rt.state.value.isVolumesPlace
        rt.state.update {
            it.copy(
                searchOpen = true,
                searchGlobal = global,
                recursive = false,
                query = "",
                visibleEntries = it.entries,
                similarCount = 0,
                searchHits = emptyList(),
                searchRunning = false,
                searchScanned = 0,
                searchMatched = 0,
                searchErrors = 0,
                searchTruncated = false,
                searchFromSaf = false,
                selectedKeys = emptySet(),
            )
        }
        if (global) pollIndexStatus()
    }

    fun closeSearch(paneId: Int = activePaneId()) {
        recordQuery(pane(paneId).state.value.query)
        clearSearchState(paneId)
    }

    /** 键盘上点搜索/回车时记入搜索历史。 */
    fun submitSearch(paneId: Int = activePaneId()) {
        recordQuery(pane(paneId).state.value.query)
    }

    private fun recordQuery(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                settings.addQuery(text)
                settings.recentQueries()
            }
            _state.update { if (it.searchHistory == list) it else it.copy(searchHistory = list) }
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { settings.clearQueries() }
            _state.update { it.copy(searchHistory = emptyList()) }
        }
    }

    fun setQuery(paneId: Int, text: String) {
        val rt = pane(paneId)
        val changed = text != rt.state.value.query
        rt.state.update { it.copy(query = text, selectedKeys = if (changed) emptySet() else it.selectedKeys) }
        val s = rt.state.value
        if (s.query.isBlank()) {
            stopSearchJobs(rt)
            rt.state.update {
                it.copy(
                    visibleEntries = it.entries,
                    similarCount = 0,
                    searchHits = emptyList(),
                    searchRunning = false,
                    searchScanned = 0,
                    searchMatched = 0,
                    searchErrors = 0,
                    searchTruncated = false,
                    searchFromSaf = false,
                )
            }
            return
        }
        if (s.searchGlobal) {
            runGlobalSearch(paneId, s.query)
            return
        }
        if (s.recursive) {
            startRecursiveSearch(paneId, s.query)
        } else {
            stopSearchJobs(rt)
            applyFilter(paneId, s.query)
        }
    }

    fun setRecursive(paneId: Int, recursive: Boolean) {
        val rt = pane(paneId)
        val wasGlobal = rt.state.value.searchGlobal
        if (rt.state.value.recursive == recursive && !wasGlobal) return
        rt.state.update {
            it.copy(
                recursive = recursive,
                searchGlobal = if (recursive) false else it.searchGlobal,
                searchHits = emptyList(),
                searchRunning = false,
                searchScanned = 0,
                searchMatched = 0,
                searchErrors = 0,
                searchTruncated = false,
                searchFromSaf = false,
            )
        }
        val s = rt.state.value
        if (s.query.isBlank()) {
            stopSearchJobs(rt)
            rt.state.update { it.copy(visibleEntries = it.entries, similarCount = 0) }
        } else if (s.recursive) {
            startRecursiveSearch(paneId, s.query)
        } else {
            stopSearchJobs(rt)
            applyFilter(paneId, s.query)
        }
    }

    /** 切换「全盘搜索」：打开后跨全部已索引卷即输即搜，关闭回到当前目录筛选。 */
    fun setGlobal(paneId: Int, global: Boolean) {
        val rt = pane(paneId)
        if (rt.state.value.searchGlobal == global) return
        stopSearchJobs(rt)
        rt.state.update {
            it.copy(
                searchGlobal = global,
                recursive = if (global) false else it.recursive,
                searchHits = emptyList(),
                searchRunning = false,
                searchScanned = 0,
                searchMatched = 0,
                searchErrors = 0,
                searchTruncated = false,
                searchFromSaf = false,
                similarCount = 0,
            )
        }
        val s = rt.state.value
        if (global) {
            pollIndexStatus()
            if (s.query.isBlank()) {
                rt.state.update { it.copy(visibleEntries = it.entries) }
            } else {
                runGlobalSearch(paneId, s.query)
            }
        } else if (s.query.isBlank()) {
            rt.state.update { it.copy(visibleEntries = it.entries, similarCount = 0) }
        } else {
            applyFilter(paneId, s.query)
        }
    }

    /** 递归搜索结果里点到文件夹：退出搜索并进入该文件夹。 */
    fun openSearchFolder(paneId: Int, entry: Entry) {
        if (!entry.isDirectory) return
        val rt = pane(paneId)
        recordQuery(rt.state.value.query)
        clearSearchState(paneId)
        rt.backStack.addLast(Place.Folder(entry.node))
        refresh(paneId)
    }

    private fun clearSearchState(paneId: Int) {
        val rt = pane(paneId)
        stopSearchJobs(rt)
        rt.state.update {
            it.copy(
                searchOpen = false,
                searchGlobal = false,
                query = "",
                visibleEntries = it.entries,
                similarCount = 0,
                searchHits = emptyList(),
                searchRunning = false,
                searchScanned = 0,
                searchMatched = 0,
                searchErrors = 0,
                searchTruncated = false,
                searchFromSaf = false,
                selectedKeys = emptySet(),
            )
        }
    }

    private fun stopPaneJobs(rt: PaneRuntime) {
        rt.listJob?.cancel()
        rt.listJob = null
        stopSearchJobs(rt)
    }

    private fun stopSearchJobs(rt: PaneRuntime) {
        rt.filterJob?.cancel()
        rt.filterJob = null
        rt.searchJob?.cancel()
        rt.searchJob = null
        rt.globalJob?.cancel()
        rt.globalJob = null
        stopNativeSearchIn(rt)
    }

    private fun stopNativeSearchIn(rt: PaneRuntime) {
        if (rt.nativeSearchActive) {
            rt.nativeSearchActive = false
            rt.nativeSearchRoot = null
            rt.nativeSearchHidden = null
            if (nativeSearchPane == rt.id) nativeSearchPane = null
            viewModelScope.launch(Dispatchers.IO) { ArkeNative.searchStop() }
        }
    }

    /** 当前目录筛选：arke-core filter_by_query（异步，避免大目录阻塞输入）。 */
    private fun applyFilter(paneId: Int, query: String) {
        val rt = pane(paneId)
        rt.filterJob?.cancel()
        val entries = rt.state.value.entries
        rt.filterJob = viewModelScope.launch {
            delay(50)
            val result = withContext(Dispatchers.Default) { filterEntries(entries, query) }
            val now = rt.state.value
            if (now.query == query && !now.recursive && now.searchOpen) {
                rt.state.update { it.copy(visibleEntries = result.entries, similarCount = result.similar) }
            }
        }
    }

    private fun startRecursiveSearch(paneId: Int, query: String) {
        val rt = pane(paneId)
        rt.filterJob?.cancel()
        rt.searchJob?.cancel()
        val place = currentFolder(paneId)
        if (place == null) {
            rt.state.update { it.copy(searchRunning = false) }
            return
        }
        val node = place.node
        if (node !is LocalNode) {
            startSafSearch(paneId, query, node)
            return
        }
        rt.state.update {
            it.copy(
                searchRunning = true,
                searchFromSaf = false,
                searchHits = emptyList(),
                searchScanned = 0,
                searchMatched = 0,
                searchErrors = 0,
                searchTruncated = false,
            )
        }
        val root = node.file.absolutePath
        rt.searchJob = viewModelScope.launch {
            delay(80)
            val showHidden = _state.value.showHidden
            val generation = withContext(Dispatchers.IO) {
                val other = nativeSearchPane
                if (other != null && other != paneId) {
                    panes[other]?.let { stopNativeSearchIn(it) }
                }
                if (rt.nativeSearchActive && rt.nativeSearchRoot == root && rt.nativeSearchHidden == showHidden) {
                    ArkeNative.searchSetQuery(query)
                } else {
                    rt.nativeSearchActive = true
                    rt.nativeSearchRoot = root
                    rt.nativeSearchHidden = showHidden
                    nativeSearchPane = paneId
                    ArkeNative.searchStart(root, showHidden, query)
                }
            }
            if (generation < 0) {
                // 原生库不可用：退回当前目录筛选，并提示用户
                rt.nativeSearchActive = false
                rt.state.update {
                    it.copy(recursive = false, searchRunning = false)
                }
                _state.update { it.copy(message = "原生搜索不可用，已改为只筛选当前文件夹", canUndo = false) }
                applyFilter(paneId, query)
                return@launch
            }
            while (isActive) {
                val snap = withContext(Dispatchers.IO) { ArkeNative.searchPoll() } ?: break
                if (snap.generation == generation) {
                    val current = rt.state.value
                    if (current.query == query && current.recursive && current.searchOpen) {
                        val hits = withContext(Dispatchers.IO) {
                            snap.hits.map { hit ->
                                val file = File(root, hit.rel)
                                val entry = Entry(
                                    node = LocalNode(file),
                                    name = hit.name,
                                    isDirectory = hit.isDir,
                                    sizeBytes = if (hit.isDir) null else hit.size,
                                    modifiedAt = hit.modifiedAt.takeIf { it > 0 },
                                )
                                SearchResultItem(
                                    entry = entry,
                                    relativePath = repo.displayLocation(file.parent ?: root),
                                    snippet = hit.snippet,
                                )
                            }
                        }
                        rt.state.update {
                            it.copy(
                                searchHits = hits,
                                searchScanned = snap.scanned,
                                searchMatched = snap.matched,
                                searchErrors = snap.errors,
                                searchTruncated = snap.truncated,
                                searchRunning = snap.searching,
                            )
                        }
                    }
                    if (!snap.searching) break
                }
                delay(120)
            }
        }
    }

    /**
     * SAF 目录（没有真实路径）的递归搜索：Kotlin 逐层遍历，每个目录交给 arke-core 的
     * filter_by_query 匹配（语法、拼音与模糊规则和当前目录筛选一致，但不做 content: 内容搜索）。
     */
    private fun startSafSearch(paneId: Int, query: String, rootNode: StorageNode) {
        val rt = pane(paneId)
        rt.state.update {
            it.copy(
                searchRunning = true,
                searchFromSaf = true,
                searchHits = emptyList(),
                searchScanned = 0,
                searchMatched = 0,
                searchErrors = 0,
                searchTruncated = false,
            )
        }
        val showHidden = _state.value.showHidden
        val baseName = rt.state.value.placeName
        rt.searchJob = viewModelScope.launch {
            delay(150)
            val hits = mutableListOf<SearchResultItem>()
            val queue = ArrayDeque<Pair<StorageNode, String>>()
            queue.add(rootNode to "")
            var scanned = 0L
            var errors = 0
            var truncated = false
            while (queue.isNotEmpty() && isActive) {
                val (dir, prefix) = queue.removeFirst()
                val children = withContext(Dispatchers.IO) {
                    runCatching { dir.list(showHidden) }.getOrElse {
                        errors++
                        emptyList()
                    }
                }
                val entries = children.map { Entry(it) }
                scanned += entries.size
                if (scanned > SCAN_LIMIT) {
                    truncated = true
                    break
                }
                val matched = withContext(Dispatchers.Default) { filterEntries(entries, query).entries }
                for (entry in matched) {
                    val rel = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                    hits += SearchResultItem(entry = entry, relativePath = "$baseName/$rel")
                }
                for (child in children) {
                    if (child.isDirectory) {
                        val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                        queue.add(child to rel)
                    }
                }
                val now = rt.state.value
                if (now.query != query || !now.recursive || !now.searchOpen) return@launch
                rt.state.update {
                    it.copy(
                        searchHits = hits.toList(),
                        searchScanned = scanned,
                        searchMatched = hits.size,
                        searchErrors = errors,
                    )
                }
                if (hits.size >= HIT_LIMIT) {
                    truncated = true
                    break
                }
            }
            val now = rt.state.value
            if (now.query == query && now.recursive && now.searchOpen) {
                rt.state.update {
                    it.copy(
                        searchRunning = false,
                        searchHits = hits.toList(),
                        searchScanned = scanned,
                        searchMatched = hits.size,
                        searchErrors = errors,
                        searchTruncated = truncated,
                    )
                }
            }
        }
    }

    // ───────────── SD 卡 / U 盘热插拔 ─────────────

    /**
     * 可移除卷挂载状态变化：
     *  - 挂载：刷新正在显示「存储位置」的栏，让新卷出现；已授权时按新的卷列表重启索引。
     *  - 移除：停留在该卷上的栏沿位置栈退回卷外最近的位置（没有就回「存储位置」），
     *    显示位置页的栏刷新以去掉该卷；通知根界面关闭该卷上的预览；已授权时重启索引。
     */
    private fun onVolumesChanged(changes: List<VolumeChange>) {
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
    private fun refreshVolumePlaces() {
        panes.entries
            .filter { it.value.backStack.lastOrNull() == Place.Volumes }
            .forEach { refresh(it.key) }
    }

    private fun onVolume(place: Place?, root: String): Boolean {
        val node = (place as? Place.Folder)?.node as? LocalNode ?: return false
        return isPathUnder(node.file.absolutePath, root)
    }

    // ───────────── 全盘索引 ─────────────

    /** 确保索引服务覆盖当前授权范围：授权后是内部存储 + 可移除卷，未授权时只有应用专属目录。 */
    fun ensureIndex() {
        if (!ArkeNative.isLoaded) return
        val app = getApplication<Application>()
        // 交给 WorkManager 的一次性任务守到扫描结束：应用切后台后也能把缓存写完
        IndexWork.runSoon(app)
        val granted = _state.value.permissionGranted
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val volumes = repo.indexVolumes(granted)
                val dir = File(app.filesDir, "index").apply { mkdirs() }
                val cache = File(dir, "index.bin").absolutePath
                val ok = ArkeNative.indexStart(cache, volumes.map { it.second.absolutePath }.toTypedArray(), INDEX_MAX_ITEMS)
                if (ok) volumes.joinToString("、") { it.first } else null
            }
            if (outcome != null) {
                _state.update { it.copy(indexRootsLabel = outcome) }
                pollIndexStatus()
            }
        }
    }

    /** 读一次索引状态（轻量，可在界面线程外随时调用）。 */
    fun pollIndexStatus() {
        if (!ArkeNative.isLoaded) return
        viewModelScope.launch {
            applyIndexStatus()
        }
    }

    private suspend fun applyIndexStatus() {
        val status = withContext(Dispatchers.IO) { ArkeNative.indexStatus() } ?: return
        if (!status.active) return
        _state.update {
            it.copy(
                indexReady = status.ready,
                indexCount = status.count,
                indexScanning = status.scanning != null,
                indexScanned = status.scanning ?: 0L,
                indexLive = status.live,
                indexPartial = status.partial,
            )
        }
    }

    /** 后台定时刷新索引状态：全盘搜索页里快一些，平时慢一些。 */
    private fun startIndexPolling() {
        if (!ArkeNative.isLoaded) return
        viewModelScope.launch {
            while (isActive) {
                val searching = panes.values.any { it.state.value.searchOpen && it.state.value.searchGlobal }
                delay(if (searching) 500 else 4000)
                applyIndexStatus()
            }
        }
    }

    /** 手动重建全盘索引（后台遍历，当前索引在重建完成前仍可查询）。 */
    fun rebuildIndex() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { ArkeNative.indexRebuild() }
            lastUndo = null
            _state.update { it.copy(message = if (ok) "已开始重建全盘索引" else "全盘索引暂不可用", canUndo = false) }
            if (ok) {
                delay(150)
                applyIndexStatus()
            }
        }
    }

    /**
     * 全盘搜索：走持久索引，只按名称与 ext:/size:/dm:/type: 等条件匹配，不读文件内容。
     * 查询在 Dispatchers.Default 上执行，输入变化时取消上一次。
     */
    private fun runGlobalSearch(paneId: Int, query: String) {
        val rt = pane(paneId)
        rt.filterJob?.cancel()
        rt.searchJob?.cancel()
        rt.globalJob?.cancel()
        stopNativeSearchIn(rt)
        if (queryHasContentTerm(query)) {
            rt.state.update {
                it.copy(
                    searchHits = emptyList(),
                    searchMatched = 0,
                    searchRunning = false,
                    searchTruncated = false,
                )
            }
            return
        }
        rt.state.update {
            it.copy(
                searchRunning = true,
                searchHits = emptyList(),
                searchMatched = 0,
                searchTruncated = false,
                searchErrors = 0,
            )
        }
        val showHidden = _state.value.showHidden
        rt.globalJob = viewModelScope.launch {
            delay(60)
            val result = withContext(Dispatchers.Default) {
                ArkeNative.indexQuery(query, GLOBAL_LIMIT, showHidden)
            }
            val now = rt.state.value
            if (now.query != query || !now.searchGlobal || !now.searchOpen) return@launch
            if (result == null) {
                rt.state.update {
                    it.copy(searchRunning = false, searchHits = emptyList(), searchMatched = 0)
                }
                return@launch
            }
            val hits = withContext(Dispatchers.IO) {
                result.hits.map { hit ->
                    val file = File(hit.path)
                    val entry = Entry(
                        node = LocalNode(file),
                        name = hit.name.ifEmpty { file.name },
                        isDirectory = hit.isDir,
                        sizeBytes = if (hit.isDir) null else hit.size,
                        modifiedAt = hit.modifiedAt.takeIf { it > 0 },
                    )
                    SearchResultItem(
                        entry = entry,
                        relativePath = repo.displayLocation(file.parent ?: hit.path),
                    )
                }
            }
            rt.state.update {
                it.copy(
                    searchRunning = false,
                    searchHits = hits,
                    searchMatched = hits.size,
                    searchTruncated = result.truncated,
                )
            }
        }
    }

    private fun queryHasContentTerm(query: String): Boolean =
        query.trim().split(Regex("\\s+")).any { it.startsWith("content:", ignoreCase = true) }

    // ───────────── 多选 ─────────────

    fun toggleSelection(paneId: Int, entry: Entry) {
        if (entry.requiresAllFilesAccess) return
        val key = entry.node.key
        val rt = pane(paneId)
        rt.state.update { s ->
            s.copy(selectedKeys = if (key in s.selectedKeys) s.selectedKeys - key else s.selectedKeys + key)
        }
        saveSession()
    }

    fun clearSelection(paneId: Int = activePaneId()) {
        pane(paneId).state.update { it.copy(selectedKeys = emptySet()) }
        saveSession()
    }

    fun selectAll(paneId: Int = activePaneId()) {
        val rt = pane(paneId)
        rt.state.update { s ->
            s.copy(
                selectedKeys = s.visibleEntries
                    .filter { !it.requiresAllFilesAccess }
                    .map { it.node.key }
                    .toSet(),
            )
        }
        saveSession()
    }

    // ───────────── 文件操作 ─────────────

    fun createFolder(rawName: String) {
        val paneId = activePaneId()
        val folder = currentFolder(paneId) ?: return
        NodeIo.validateFileName(rawName)?.let { msg ->
            _state.update { it.copy(message = msg, canUndo = false) }
            return
        }
        launchBusy("正在新建文件夹") {
            val created = repo.createFolder(folder, rawName)
            lastUndo = UndoOp.CreateFolder(created)
            "已创建文件夹「${created.name}」"
        }
    }

    fun rename(entry: Entry, rawName: String) {
        NodeIo.validateFileName(rawName)?.let { msg ->
            _state.update { it.copy(message = msg, canUndo = false) }
            return
        }
        launchBusy("正在重命名") {
            val after = repo.rename(entry, rawName)
            pane(activePaneId()).state.update { it.copy(selectedKeys = emptySet()) }
            if (after.name == entry.name) {
                "名称没有变化"
            } else {
                lastUndo = UndoOp.Rename(after, entry.name)
                "已重命名为「${after.name}」"
            }
        }
    }

    /** 批量重命名：按对话框生成的计划执行。 */
    fun batchRename(plan: RenamePlan) {
        if (plan.error != null) {
            _state.update { it.copy(message = plan.error, canUndo = false) }
            return
        }
        if (plan.changedCount == 0) {
            _state.update { it.copy(message = "名称没有变化", canUndo = false) }
            return
        }
        launchBusy("正在批量重命名") {
            val outcome = repo.batchRename(plan.previews)
            pane(activePaneId()).state.update { it.copy(selectedKeys = emptySet()) }
            buildString {
                append("已重命名 ${outcome.renamed} 项")
                if (outcome.failed.isNotEmpty()) {
                    append("，${outcome.failed.size} 项失败：${outcome.failed.first()}")
                }
            }
        }
    }

    fun deleteSelected() {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        val paneId = activePaneId()
        submitTask(
            TaskSpec(
                kind = TaskKind.TRASH,
                title = "移到回收站（${entries.size} 项）",
            ) { ctx ->
                val outcome = repo.moveToTrash(
                    entries = entries,
                    onProgress = { detail -> ctx.detail(detail) },
                    onBytes = { done, total -> ctx.bytes(done, total) },
                )
                val message = when {
                    outcome.moved == 0 -> "删除失败：${outcome.failed.firstOrNull() ?: "未知原因"}"
                    outcome.failed.isNotEmpty() ->
                        "已把 ${outcome.moved} 项移入回收站，${outcome.failed.size} 项失败：${outcome.failed.first()}"
                    else -> "已把 ${outcome.moved} 项移入回收站，点「撤销」可立即还原"
                }
                TaskResult(
                    message = message,
                    undo = if (outcome.movedIds.isNotEmpty()) UndoOp.Trash(outcome.movedIds) else null,
                    clearSelectionPaneId = paneId,
                )
            },
        )
    }

    fun copySelected() = markClipboard(move = false)

    fun moveSelected() = markClipboard(move = true)

    /** 把选中的文件/文件夹压成 zip 放到当前（活动栏的）文件夹。 */
    fun compressSelected() {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        val paneId = activePaneId()
        val folder = currentFolder(paneId) ?: return
        val base = if (entries.size == 1) {
            val name = entries.first().name
            name.substringBeforeLast('.', name).ifBlank { name }
        } else {
            pane(paneId).state.value.placeName.takeIf { it.isNotBlank() && it != "0" } ?: "压缩包"
        }
        val zipName = if (base.endsWith(".zip", ignoreCase = true)) base else "$base.zip"
        submitTask(
            TaskSpec(
                kind = TaskKind.COMPRESS,
                title = "压缩为 zip（${entries.size} 项）",
            ) { ctx ->
                val outcome = ZipCreator.create(entries, folder.node, zipName) { done, total, _ ->
                    ctx.bytes(done, total)
                }
                val message = buildString {
                    append("已压缩为「${outcome.name}」：${outcome.files} 个文件")
                    if (outcome.dirs > 0) append("、${outcome.dirs} 个文件夹")
                    if (outcome.bytes > 0) {
                        append("，原始 ${Formatter.formatShortFileSize(getApplication(), outcome.bytes)}")
                    }
                }
                TaskResult(
                    message = message,
                    undo = UndoOp.Zip(outcome.node),
                    clearSelectionPaneId = paneId,
                )
            },
        )
    }

    /** 双栏：把活动栏选中的项复制到另一栏当前文件夹。 */
    fun copySelectedToOtherPane() = transferSelectedToOther(move = false)

    /** 双栏：把活动栏选中的项移动到另一栏当前文件夹。 */
    fun moveSelectedToOtherPane() = transferSelectedToOther(move = true)

    private fun transferSelectedToOther(move: Boolean) {
        val otherId = otherPaneOrNull()
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        if (otherId == null) {
            _state.update { it.copy(message = "请先打开双栏模式", canUndo = false) }
            return
        }
        val folder = currentFolder(otherId)
        if (folder == null) {
            _state.update { it.copy(message = "另一栏还没进入文件夹，先点开一个位置", canUndo = false) }
            return
        }
        pasteInto(otherId, Clipboard(entries, move))
    }

    private fun markClipboard(move: Boolean) {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        lastUndo = null
        _state.update {
            it.copy(
                clipboard = Clipboard(entries, move),
                canUndo = false,
                message = if (move) {
                    "已标记 ${entries.size} 项，进入目标文件夹后点「粘贴到此」"
                } else {
                    "已复制 ${entries.size} 项，进入目标文件夹后点「粘贴到此」"
                },
            )
        }
        pane(activePaneId()).state.update { it.copy(selectedKeys = emptySet()) }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboard = null) }
    }

    fun paste() {
        val clip = _state.value.clipboard ?: return
        pasteInto(activePaneId(), clip)
    }

    /** 把剪贴板内容粘贴到指定栏的当前文件夹（另一栏也可以是目标）。 */
    private fun pasteInto(paneId: Int, clip: Clipboard) {
        val folder = currentFolder(paneId)
        if (folder == null) {
            lastUndo = null
            _state.update {
                it.copy(
                    message = "请先在这个栏进入目标文件夹再粘贴",
                    clipboard = if (clip === _state.value.clipboard) null else it.clipboard,
                    canUndo = false,
                )
            }
            return
        }
        val destLabel = pane(paneId).state.value.placeName
        val verb = if (clip.move) "移动" else "复制"
        submitTask(
            TaskSpec(
                kind = if (clip.move) TaskKind.MOVE else TaskKind.COPY,
                title = "$verb ${clip.entries.size} 项到「$destLabel」",
            ) { ctx ->
                val outcome = repo.paste(
                    entries = clip.entries,
                    dest = folder.node,
                    move = clip.move,
                    onProgress = { detail -> ctx.detail(detail) },
                    onBytes = { done, total -> ctx.bytes(done, total) },
                    onConflict = { entry, existing, index, total ->
                        ctx.conflict(entry.name, existing.isDirectory, index, total, clip.move)
                    },
                )
                val message = buildString {
                    append(if (outcome.cancelled) "已取消，" else "")
                    append("已${verb} ${outcome.created.size} 项")
                    if (outcome.skipped > 0) append("，跳过 ${outcome.skipped} 项")
                    if (outcome.failures.isNotEmpty()) {
                        append("，${outcome.failures.size} 项失败：${outcome.failures.first()}")
                    }
                }
                TaskResult(
                    message = message,
                    undo = if (outcome.created.isNotEmpty()) UndoOp.Paste(outcome.created, clip.move) else null,
                    clearClipboardId = if (!outcome.cancelled) clip.id else null,
                )
            },
        )
    }

    // ───────────── 任务中心联动 ─────────────

    /** 把耗时操作交给应用级任务中心：界面不阻塞，切后台/锁屏后由前台服务继续跑。 */
    private fun submitTask(spec: TaskSpec) {
        lastUndo = null
        _state.update { it.copy(message = null, canUndo = false) }
        taskManager.submit(spec)
    }

    /** 任务在主线程结束时收到：更新提示 / 撤销 / 剪贴板与选中状态，并刷新当前标签页。 */
    private fun onTaskFinished(event: TaskFinished) {
        if (event.undo != null) lastUndo = event.undo
        if (event.clearClipboardId != null && _state.value.clipboard?.id == event.clearClipboardId) {
            _state.update { it.copy(clipboard = null) }
        }
        val clearPane = event.clearSelectionPaneId
        if (clearPane != null && panes.containsKey(clearPane)) {
            pane(clearPane).state.update { it.copy(selectedKeys = emptySet()) }
        }
        // 只有本次任务本身留下撤销凭据时才显示「撤销」，避免拿旧操作的撤销去配新消息
        _state.update { it.copy(message = event.message, canUndo = event.undo != null && lastUndo != null) }
        refreshActiveTab()
    }

    /** 撤销最近一次操作（删除/重命名/新建文件夹/粘贴/压缩）。 */
    fun undoLast() {
        val op = lastUndo ?: return
        lastUndo = null
        _state.update { it.copy(canUndo = false) }
        when (op) {
            is UndoOp.Trash -> launchBusy("正在撤销") {
                val outcome = repo.restoreTrashMany(op.ids)
                when {
                    outcome.restored == op.ids.size -> "已撤销：还原 ${outcome.restored} 项"
                    outcome.restored > 0 ->
                        "已还原 ${outcome.restored} 项，${outcome.failed.size} 项未能还原：${outcome.failed.firstOrNull().orEmpty()}"

                    else -> "未能撤销：${outcome.failed.firstOrNull() ?: "原位置已不可写"}"
                }
            }

            is UndoOp.Rename -> launchBusy("正在撤销") {
                try {
                    repo.renameNode(op.nodeAfter, op.oldName)
                    "已撤销重命名，改回「${op.oldName}」"
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    throw IllegalStateException("无法撤销：${t.message ?: "重命名失败"}")
                }
            }

            is UndoOp.CreateFolder -> launchBusy("正在撤销") {
                if (repo.deleteIfEmpty(op.node)) {
                    "已撤销：删除了新建的文件夹「${op.node.name}」"
                } else {
                    throw IllegalStateException("无法撤销：「${op.node.name}」里已有内容")
                }
            }

            is UndoOp.Zip -> launchBusy("正在撤销") {
                if (op.node.exists() && op.node.delete()) {
                    "已撤销：删除了压缩包「${op.node.name}」"
                } else {
                    throw IllegalStateException("无法撤销：压缩包已不存在或无法删除")
                }
            }

            is UndoOp.Paste -> launchBusy("正在撤销") {
                val outcome = repo.undoPaste(
                    created = op.created,
                    move = op.move,
                    onProgress = { detail -> busyProgress("撤销 $detail") },
                    onBytes = { done, total -> busyBytes(done, total) },
                )
                when {
                    outcome.failed.isEmpty() && op.move -> "已撤销：把 ${outcome.reverted} 项移回原处"
                    outcome.failed.isEmpty() -> "已撤销：删除了 ${outcome.reverted} 项新复制的项目"
                    else -> "已撤销 ${outcome.reverted} 项，${outcome.failed.size} 项失败：${outcome.failed.first()}"
                }
            }
        }
    }

    fun cancelBusy() {
        busyJob?.cancel()
    }

    fun consumeMessage() {
        lastUndo = null
        _state.update { it.copy(message = null, canUndo = false) }
    }

    private fun busyProgress(detail: String) {
        _state.update { s ->
            val busy = s.busy ?: return@update s
            s.copy(busy = busy.copy(detail = detail, progress = null))
        }
    }

    /** 跨卷复制/压缩时更新字节进度（有总大小时显示百分比，否则只显示已处理量）。 */
    private fun busyBytes(done: Long, total: Long?) {
        _state.update { s ->
            val busy = s.busy ?: return@update s
            val app = getApplication<Application>()
            val detail = if (total != null && total > 0) {
                val pct = ((done.toDouble() / total) * 100).toInt().coerceIn(0, 100)
                "${Formatter.formatShortFileSize(app, done)} / ${Formatter.formatShortFileSize(app, total)} · $pct%"
            } else {
                "已处理 ${Formatter.formatShortFileSize(app, done)}"
            }
            val fraction = if (total != null && total > 0) {
                (done.toFloat() / total).coerceIn(0f, 1f)
            } else {
                busy.progress
            }
            s.copy(busy = busy.copy(detail = detail, progress = fraction))
        }
    }

    /** 跑一个带进度弹窗的操作：完成后刷新当前标签页可见的栏，并把结果通过 Snackbar 报出来。 */
    private fun launchBusy(title: String, block: suspend () -> String) {
        busyJob = viewModelScope.launch {
            lastUndo = null
            _state.update {
                it.copy(busy = BusyState(title), message = null, canUndo = false)
            }
            try {
                val done = block()
                _state.update { it.copy(busy = null, message = done, canUndo = lastUndo != null) }
                refreshActiveTab()
            } catch (c: CancellationException) {
                lastUndo = null
                _state.update { it.copy(busy = null, message = "操作已取消", canUndo = false) }
                refreshActiveTab()
            } catch (t: Throwable) {
                lastUndo = null
                val reason = t.message ?: t.javaClass.simpleName
                val text = if (t is IOException || t is IllegalStateException || t is IllegalArgumentException) {
                    reason
                } else {
                    "操作失败：$reason"
                }
                _state.update { it.copy(busy = null, message = text, canUndo = false) }
                refreshActiveTab()
            }
        }
    }

    /** 刷新当前标签页里可见的栏（文件操作后让双栏两边的列表同步）。 */
    fun refreshActiveTab() {
        val tab = tabs.firstOrNull { it.id == _state.value.activeTabId } ?: return
        val ids = if (_state.value.dualMode) tab.paneIds else tab.paneIds.take(1)
        ids.forEach { refresh(it) }
    }

    fun refresh(paneId: Int = activePaneId()) {
        val rt = pane(paneId)
        val place = rt.backStack.lastOrNull() ?: return
        rt.loaded = true
        val pendingSelected = pendingSelections.remove(paneId)
        val prefs = folderPrefs.resolve((place as? Place.Folder)?.node)
        val viewMode = if (place is Place.Volumes) ViewMode.LIST else (prefs.viewMode ?: ViewMode.LIST)
        val sortOrder = prefs.sortOrder ?: SortOrder()
        rt.state.update {
            it.copy(
                placeName = place.displayName,
                placePath = place.pathLabel,
                isVolumesPlace = place is Place.Volumes,
                loading = true,
                error = null,
                canGoUp = rt.backStack.size > 1,
                selectedKeys = emptySet(),
                viewMode = viewMode,
                sortOrder = sortOrder,
            )
        }
        publishTabs()
        if (pendingSelected == null) saveSession()
        rt.listJob?.cancel()
        val showHidden = _state.value.showHidden
        rt.listJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val r = runCatching { repo.list(place, showHidden, sortOrder) }
                r.onSuccess { if (place is Place.Folder) placesStore.addRecent(repo.refOf(place)) }
                r
            }
            if (rt.backStack.lastOrNull() != place) return@launch
            val latestRecents = placesStore.recents
            result.onSuccess { entries ->
                val restoredSelection = if (pendingSelected != null) {
                    entries.filter { !it.requiresAllFilesAccess && it.node.key in pendingSelected }
                        .map { it.node.key }
                        .toSet()
                } else {
                    null
                }
                rt.state.update {
                    it.copy(
                        entries = entries,
                        visibleEntries = entries,
                        loading = false,
                        error = null,
                        selectedKeys = restoredSelection ?: it.selectedKeys,
                    )
                }
                _state.update { if (it.recents == latestRecents) it else it.copy(recents = latestRecents) }
                publishTabs()
                if (restoredSelection != null) saveSession()
                afterEntriesChanged(paneId)
            }.onFailure { err ->
                rt.state.update {
                    it.copy(
                        entries = emptyList(),
                        visibleEntries = emptyList(),
                        loading = false,
                        error = err.message ?: "读取目录失败",
                    )
                }
                publishTabs()
            }
        }
    }

    /** 列目录/排序/隐藏开关变化后，把当前的筛选或递归搜索重新对上。 */
    private fun afterEntriesChanged(paneId: Int) {
        val rt = pane(paneId)
        val s = rt.state.value
        if (!s.searchOpen || s.query.isBlank()) {
            rt.state.update { it.copy(visibleEntries = it.entries, similarCount = 0) }
            return
        }
        if (s.searchGlobal) {
            runGlobalSearch(paneId, s.query)
        } else if (s.recursive) {
            startRecursiveSearch(paneId, s.query)
        } else {
            applyFilter(paneId, s.query)
        }
    }

    suspend fun readBytes(entry: Entry): ByteArray =
        withContext(Dispatchers.IO) { repo.readBytes(entry) }

    // ───────────── 属性 / 信息 ─────────────

    suspend fun computeSha256(entry: Entry, onProgress: (Long) -> Unit): String =
        withContext(Dispatchers.IO) { FileInspect.sha256(entry.node, onProgress) }

    suspend fun computeDirectorySummary(entry: Entry, onProgress: (Long) -> Unit): Pair<Int, Long> =
        withContext(Dispatchers.IO) { FileInspect.directorySummary(entry.node, onProgress) }

    fun describeLocation(entry: Entry): String = when (val node = entry.node) {
        is LocalNode -> repo.displayLocation(node.file.absolutePath)
        else -> node.locationLabel
    }

    // ───────────── 系统入口（分享接收 / 用 Arke 打开 / 固定到桌面） ─────────────

    /** 处理从外部应用或桌面快捷方式进入 Arke 的请求。 */
    fun handleSystemRequest(request: SystemRequest) {
        when (request) {
            is SystemRequest.OpenFolder -> viewModelScope.launch { openFolderPath(request.path) }
            is SystemRequest.OpenUri -> viewModelScope.launch { openExternalUri(request.uri) }
            is SystemRequest.Receive -> receiveShared(request.uris, request.text)
        }
    }

    /** 把当前文件夹固定为桌面快捷方式（仅本机文件夹，授权文件夹暂不支持）。 */
    fun pinCurrentFolderToDesktop() {
        val place = currentFolder()
        if (place == null) {
            postMessage("请先进入一个文件夹")
            return
        }
        val node = place.node as? LocalNode
        if (node == null) {
            postMessage("授权文件夹暂不支持固定到桌面，只能固定本机文件夹")
            return
        }
        val label = place.displayName
        val ok = FolderShortcut.requestPin(getApplication(), node.file, label)
        postMessage(
            if (ok) "已请求创建「${FileNames.shortcutLabel(label)}」的桌面快捷方式，请在桌面确认"
            else "当前桌面不支持固定快捷方式",
        )
    }

    private fun postMessage(text: String) {
        _state.update { it.copy(message = text, canUndo = false) }
    }

    private suspend fun openFolderPath(path: String) {
        val error = jumpToPath(activePaneId(), path)
        if (error == null) {
            _systemEvents.trySend(SystemUiEvent.ShowFolder(path))
        } else {
            postMessage(error)
        }
    }

    private fun receiveShared(uris: List<Uri>, text: String?) {
        val app = getApplication<Application>()
        val target = ReceiveStore.resolve(app)
        val what = if (uris.isEmpty()) "文本" else "${uris.size} 个文件"
        taskManager.submit(TaskOperations.receive(app, target, uris, text))
        postMessage("正在接收${what}到「${target.label}」，进度见通知或「任务」")
    }

    private suspend fun openExternalUri(uri: Uri) {
        val app = getApplication<Application>()
        when (uri.scheme?.lowercase()) {
            "file" -> openLocalFile(uri.path)
            "content" -> openContentUri(app, uri)
            else -> postMessage("不支持的文件地址：$uri")
        }
    }

    /** `file://` 路径：目录直接跳转；能预览的文件直接预览；其他类型定位到所在文件夹。 */
    private suspend fun openLocalFile(path: String?) {
        val file = path?.let { File(it) }
        if (file == null || !file.exists()) {
            postMessage("找不到要打开的文件")
            return
        }
        if (file.isDirectory) {
            openFolderPath(file.absolutePath)
            return
        }
        if (fileKindOf(file.name) == FileKind.UNKNOWN) {
            val parent = file.parentFile
            if (parent != null && parent.isDirectory) {
                val error = jumpToPath(activePaneId(), parent.absolutePath)
                if (error == null) {
                    _systemEvents.trySend(SystemUiEvent.ShowFolder(parent.absolutePath))
                    postMessage("已定位到「${file.name}」所在文件夹（暂不支持预览此类型）")
                } else {
                    postMessage(error)
                }
            } else {
                postMessage("暂不支持预览此类型：${file.name}")
            }
            return
        }
        if (!file.canRead() && !AllFilesAccess.isGranted(getApplication())) {
            postMessage("没有读取权限，请先授予「所有文件访问」")
            return
        }
        _systemEvents.trySend(SystemUiEvent.ShowPreview(Entry(LocalNode(file))))
    }

    /**
     * `content://` 外部文件：能预览的类型直接用单文件 SAF 节点打开（只读流，不复制）；
     * 不能预览的类型交给任务中心保存到接收目录，之后可在 Arke 里再用其他应用打开。
     */
    private suspend fun openContentUri(app: Application, uri: Uri) {
        val meta = ReceiveStore.query(app, uri)
        if (meta.isDirectory) {
            postMessage("暂不支持直接打开外部文件夹")
            return
        }
        val displayName = meta.name?.takeIf { it.isNotBlank() } ?: "外部文件"
        if (fileKindOf(displayName) == FileKind.UNKNOWN) {
            val target = ReceiveStore.resolve(app)
            taskManager.submit(TaskOperations.receive(app, target, listOf(uri), null))
            postMessage("暂不支持预览此类型，正在保存到「${target.label}」")
            return
        }
        val doc = runCatching { DocumentFile.fromSingleUri(app, uri) }.getOrNull()
        if (doc == null || !doc.exists()) {
            postMessage("无法读取要打开的文件")
            return
        }
        val node = SafNode(app, doc, uri, emptyList())
        _systemEvents.trySend(SystemUiEvent.ShowPreview(Entry(node, name = displayName)))
    }

    private companion object {
        const val SCAN_LIMIT = 200_000L
        const val HIT_LIMIT = 500

        /** 全盘索引最多收录的条目数：超过后不再进入更深目录，避免把手机存储整个吞掉。 */
        const val INDEX_MAX_ITEMS = 300_000

        /** 全盘搜索一次最多显示多少条命中。 */
        const val GLOBAL_LIMIT = 300

        /** 会话里每个栏最多记住多少条选中项。 */
        const val SESSION_MAX_SELECTED = 500
    }
}
