package com.lx.manager.ui.browser

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lx.manager.core.files.FileInspect
import com.lx.manager.core.files.SortColumn
import com.lx.manager.core.files.SortOrder
import com.lx.manager.core.media.Thumbnails
import com.lx.manager.core.prefs.AppSettings
import com.lx.manager.core.prefs.EntryRef
import com.lx.manager.core.prefs.PinnedStore
import com.lx.manager.core.prefs.FolderPrefsStore
import com.lx.manager.core.prefs.PlaceRef
import com.lx.manager.core.prefs.PlacesStore
import com.lx.manager.core.prefs.SessionStore
import com.lx.manager.core.prefs.ShelfStore
import com.lx.manager.core.prefs.ViewMode
import com.lx.manager.core.remote.RemoteUrls
import com.lx.manager.core.storage.AllFilesAccess
import com.lx.manager.core.storage.Entry
import com.lx.manager.core.storage.LocalNode
import com.lx.manager.core.storage.Place
import com.lx.manager.core.storage.StorageNode
import com.lx.manager.core.storage.StorageRepository
import com.lx.manager.core.storage.StorageWatcher
import com.lx.manager.core.task.TaskManager
import com.lx.manager.core.task.UndoOp
import com.lx.manager.nativebridge.ArkeNative
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 浏览器状态机：多标签页 + 双栏 + 每栏独立的位置栈/列目录/多选/搜索，外加文件操作、
 * 书签与最近位置。排序与匹配规则来自 arke-core（通过 [ArkeNative]），目录模型仍是统一的 [StorageNode]。
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    internal val repo = StorageRepository(application.applicationContext)
    private val folderPrefs = FolderPrefsStore(application.applicationContext)
    private val placesStore = PlacesStore(application.applicationContext)
    private val pinnedStore = PinnedStore(application.applicationContext)
    private val shelfStore = ShelfStore(application.applicationContext)
    internal val settings = AppSettings(application.applicationContext)
    internal val sessionStore = SessionStore(application.applicationContext)

    internal val panes = LinkedHashMap<Int, PaneRuntime>()
    internal val tabs = mutableListOf<TabData>()
    internal val activePanePerTab = mutableMapOf<Int, Int>()
    private var nextPaneId = 1
    internal var nextTabId = 1
    /** 会话恢复后等待列表返回时套用的选中项（节点 key）。 */
    internal val pendingSelections = mutableMapOf<Int, Set<String>>()

    internal var busyJob: Job? = null
    /** 最近一次可撤销的操作（提示条上点「撤销」时执行）。 */
    @Volatile
    internal var lastUndo: UndoOp? = null
    internal val taskManager = TaskManager.get(application.applicationContext)
    private val storageWatcher = StorageWatcher(application.applicationContext) { changes ->
        onVolumesChanged(changes)
    }
    /** 系统入口的界面事件：Channel 会缓存到根界面开始收集为止（冷启动时 Intent 先于组合到达）。 */
    internal val _systemEvents = Channel<SystemUiEvent>(Channel.BUFFERED)
    val systemEvents = _systemEvents.receiveAsFlow()
    /** 原生递归搜索是全进程共享的，记住当前哪个栏在用。 */
    @Volatile
    internal var nativeSearchPane: Int? = null

    internal val _state = MutableStateFlow(
        BrowserUiState(
            permissionGranted = AllFilesAccess.isGranted(application),
            showHidden = settings.showHidden,
            nativeVersion = ArkeNative.version(),
            bookmarks = placesStore.bookmarks,
            recents = placesStore.recents,
            searchHistory = settings.recentQueries(),
            pinned = pinnedStore.pinned,
            shelf = shelfStore.items,
            remoteConnections = repo.remoteStore.connections(),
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
            // 平板首次启动（没有上次会话）时默认进入双栏；用户手动退出后由会话记住。
            if (settings.tabletAutoDual && isTabletDevice()) setDualMode(true)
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

    // ───────────── 栏 / 标签页 / 双栏 ─────────────

    fun activePaneId(): Int = _state.value.activePaneId

    fun paneFlow(paneId: Int): StateFlow<PaneUiState> =
        (panes[paneId] ?: panes.values.first()).flow

    internal fun pane(paneId: Int): PaneRuntime =
        panes[paneId] ?: panes.values.first()

    internal fun createPane(): PaneRuntime {
        val rt = PaneRuntime(nextPaneId++)
        rt.backStack.addLast(Place.Volumes)
        panes[rt.id] = rt
        return rt
    }

    /** 把当前标签页列表同步到全局界面状态（有变化才写，避免无谓重组）。 */
    internal fun publishTabs() {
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

    internal fun otherPaneOrNull(): Int? {
        val active = activePaneId()
        val tab = tabs.firstOrNull { active in it.paneIds } ?: return null
        return tab.paneIds.firstOrNull { it != active }
    }

    internal fun currentFolder(paneId: Int = activePaneId()): Place.Folder? =
        panes[paneId]?.backStack?.lastOrNull() as? Place.Folder

    fun selectedEntriesFor(paneId: Int): List<Entry> {
        val s = pane(paneId).state.value
        return s.visibleEntries.filter { !it.requiresAllFilesAccess && it.node.key in s.selectedKeys }
    }

    fun selectedEntries(): List<Entry> = selectedEntriesFor(activePaneId())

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

    /** 平板设备（最小宽度 ≥ 600dp）判定，用于默认双栏。 */
    private fun isTabletDevice(): Boolean =
        getApplication<Application>().resources.configuration.smallestScreenWidthDp >= 600

    fun toggleHidden() = setShowHidden(!_state.value.showHidden)

    /** 显示 / 不显示隐藏文件：写入设置并刷新所有栏。 */
    fun setShowHidden(value: Boolean) {
        if (_state.value.showHidden == value) return
        _state.update { it.copy(showHidden = value) }
        settings.showHidden = value
        panes.keys.toList().forEach { refresh(it) }
        saveSession()
    }

    // ───────────── 收藏置顶 / 暂存架 ─────────────

    /** 当前文件夹是否已收藏置顶。 */
    fun isCurrentFolderPinned(paneId: Int = activePaneId()): Boolean {
        val place = currentFolder(paneId) ?: return false
        val key = place.node.key
        return _state.value.pinned.any { it.key == key }
    }

    /** 当前选中项是否全部已置顶（「全部取消置顶」按钮文案用）。 */
    fun selectedAllPinned(paneId: Int = activePaneId()): Boolean {
        val entries = selectedEntriesFor(paneId)
        if (entries.isEmpty()) return false
        val keys = _state.value.pinned.mapTo(HashSet()) { it.key }
        return entries.all { it.node.key in keys }
    }

    /** 把选中的文件 / 文件夹加入或移出收藏置顶。 */
    fun togglePinSelected(paneId: Int = activePaneId()) {
        val entries = selectedEntriesFor(paneId)
        if (entries.isEmpty()) return
        val refs = entries.mapNotNull { EntryRef.from(it) }
        if (refs.isEmpty()) return
        val keys = refs.mapTo(HashSet()) { it.key }
        val allPinned = keys.all { key -> pinnedStore.pinned.any { it.key == key } }
        val message = if (allPinned) {
            pinnedStore.removeAll(keys)
            "已取消置顶 ${refs.size} 项"
        } else {
            pinnedStore.addAll(refs)
            "已置顶 ${refs.size} 项，始终显示在列表最前"
        }
        pane(paneId).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
        _state.update { it.copy(pinned = pinnedStore.pinned, message = message, canUndo = false) }
    }

    /** 在「更多」菜单里收藏 / 取消收藏当前文件夹。 */
    fun togglePinCurrentFolder(paneId: Int = activePaneId()) {
        val place = currentFolder(paneId) ?: return
        val ref = EntryRef.fromNode(place.node, place.displayName) ?: return
        val pinned = pinnedStore.pinned.any { it.key == ref.key }
        val message = if (pinned) {
            pinnedStore.remove(ref.key)
            "已取消置顶「${ref.name}」"
        } else {
            pinnedStore.addAll(listOf(ref))
            "已置顶「${ref.name}」，会出现在首页与列表最前"
        }
        _state.update { it.copy(pinned = pinnedStore.pinned, message = message, canUndo = false) }
    }

    fun removePin(key: String) {
        pinnedStore.remove(key)
        _state.update { it.copy(pinned = pinnedStore.pinned) }
    }

    /** 把选中的项加入暂存架（不清空已有项，不移动原文件）。 */
    fun addSelectedToShelf(paneId: Int = activePaneId()) {
        val entries = selectedEntriesFor(paneId)
        if (entries.isEmpty()) return
        val refs = entries.mapNotNull { EntryRef.from(it) }
        val added = shelfStore.addAll(refs)
        val message = if (added > 0) {
            "已加入暂存架 $added 项，可从「更多 → 暂存架」查看"
        } else {
            "所选项目已在暂存架中"
        }
        pane(paneId).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
        _state.update { it.copy(shelf = shelfStore.items, message = message, canUndo = false) }
    }

    fun removeFromShelf(key: String) {
        shelfStore.remove(key)
        _state.update { it.copy(shelf = shelfStore.items) }
    }

    fun clearShelf() {
        shelfStore.clear()
        _state.update { it.copy(shelf = emptyList()) }
    }

    /** 把暂存架里的项复制 / 移动到活动栏的当前文件夹；原文件解析失败时跳过。 */
    fun pasteShelf(move: Boolean) {
        val refs = _state.value.shelf
        if (refs.isEmpty()) return
        val paneId = activePaneId()
        if (currentFolder(paneId) == null) {
            _state.update { it.copy(message = "请先进入目标文件夹，再粘贴暂存架", canUndo = false) }
            return
        }
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                refs.mapNotNull { ref -> runCatching { repo.resolveEntryRef(ref) }.getOrNull() }
            }
            if (entries.isEmpty()) {
                _state.update {
                    it.copy(message = "暂存架里的项目已找不到，可能已被移动或删除", canUndo = false)
                }
                return@launch
            }
            pasteInto(paneId, Clipboard(entries, move))
        }
    }

    /** 打开置顶条 / 暂存架里的项目：文件夹跳转过去，文件直接预览。 */
    fun openEntryRef(paneId: Int, ref: EntryRef) {
        viewModelScope.launch {
            val entry = withContext(Dispatchers.IO) { runCatching { repo.resolveEntryRef(ref) }.getOrNull() }
            if (entry == null) {
                _state.update {
                    it.copy(message = "找不到「${ref.name}」：位置可能已移动或删除", canUndo = false)
                }
                return@launch
            }
            if (entry.requiresAllFilesAccess && !_state.value.permissionGranted) {
                _state.update {
                    it.copy(message = "打开「${ref.name}」需要先授予「所有文件访问」权限", canUndo = false)
                }
                return@launch
            }
            if (entry.isDirectory) {
                val folder = repo.enter(Place.Volumes, entry)
                if (folder == null) {
                    _state.update { it.copy(message = "找不到「${ref.name}」", canUndo = false) }
                } else {
                    jumpTo(paneId, folder)
                }
            } else {
                _systemEvents.trySend(SystemUiEvent.ShowPreview(entry))
            }
        }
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

    fun describeRef(ref: PlaceRef): String = when {
        ref.treeUri != null -> "SAF 授权文件夹"
        RemoteUrls.isRemoteUrl(ref.path) -> ref.path
        else -> repo.displayLocation(ref.path)
    }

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

    /** 把当前文件夹的视图与排序记下来；「存储位置」页记成默认设置。 */
    private fun saveCurrentPrefs(paneId: Int) {
        val s = pane(paneId).state.value
        val node = if (s.isVolumesPlace) null else currentFolder(paneId)?.node
        folderPrefs.saveFor(node, s.viewMode, s.sortOrder)
    }

    /** 没有单独记住视图的文件夹使用的默认视图。 */
    fun defaultViewMode(): ViewMode {
        val prefs = folderPrefs.defaultPrefs()
        return prefs.viewMode ?: ViewMode.LIST
    }

    /** 在设置里修改默认视图：只影响没有自己视图记录的文件夹，当前栏立即按新默认重新加载。 */
    fun setDefaultView(mode: ViewMode) {
        folderPrefs.saveDefaultView(mode)
        refreshActiveTab()
    }

    // ───────────── 多选 ─────────────

    fun toggleSelection(paneId: Int, entry: Entry) {
        if (entry.requiresAllFilesAccess) return
        val key = entry.node.key
        val rt = pane(paneId)
        rt.state.update { s ->
            s.copy(
                selectedKeys = if (key in s.selectedKeys) s.selectedKeys - key else s.selectedKeys + key,
                selectionAnchorKey = key,
            )
        }
        saveSession()
    }

    fun clearSelection(paneId: Int = activePaneId()) {
        pane(paneId).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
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
                selectionAnchorKey = null,
            )
        }
        saveSession()
    }

    /**
     * 选择状态下的左滑范围选择：从锚点（上一次选中/滑到的项）到 [targetKey] 之间全部选中，
     * 并把锚点移到 [targetKey]，方便继续滑动连续扩展。
     */
    fun selectRange(paneId: Int, targetKey: String) {
        val rt = pane(paneId)
        val snapshot = rt.state.value
        if (snapshot.selectedKeys.isEmpty()) return
        val keys = snapshot.visibleEntries.map { it.node.key }
        val picked = rangeSelectKeys(keys, snapshot.selectionAnchorKey, targetKey)
        if (picked.isEmpty()) return
        val allowed = snapshot.visibleEntries
            .filter { !it.requiresAllFilesAccess && it.node.key in picked }
            .map { it.node.key }
            .toSet()
        if (allowed.isEmpty()) return
        rt.state.update {
            it.copy(
                selectedKeys = it.selectedKeys + allowed,
                selectionAnchorKey = targetKey,
            )
        }
        saveSession()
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
                selectionAnchorKey = null,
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
                handleRemoteFailure(err, place as? Place.Folder)
            }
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

}
