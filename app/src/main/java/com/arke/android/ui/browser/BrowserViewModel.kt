package com.arke.android.ui.browser

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arke.android.core.AllFilesAccess
import com.arke.android.core.ConflictDecision
import com.arke.android.core.Entry
import com.arke.android.core.FileInspect
import com.arke.android.core.FolderPrefsStore
import com.arke.android.core.LocalNode
import com.arke.android.core.NodeIo
import com.arke.android.core.PasteCreated
import com.arke.android.core.RenamePlan
import com.arke.android.core.Place
import com.arke.android.core.SortColumn
import com.arke.android.core.SortOrder
import com.arke.android.core.StorageNode
import com.arke.android.core.StorageRepository
import com.arke.android.core.Thumbnails
import com.arke.android.core.ViewMode
import com.arke.android.core.ZipCreator
import com.arke.android.core.filterEntries
import com.arke.android.nativebridge.ArkeNative
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 待粘贴的剪贴板：一批被复制或标记移动的项。 */
data class Clipboard(val entries: List<Entry>, val move: Boolean)

/** 长操作进行中的弹窗内容；[progress] 为 null 时进度条不确定。 */
data class BusyState(val title: String, val detail: String? = null, val progress: Float? = null)

/** 粘贴遇到同名项时展示给用户的询问。 */
data class ConflictPrompt(
    val entryName: String,
    val move: Boolean,
    val index: Int,
    val total: Int,
    val existingIsDirectory: Boolean,
)

/** 最近一次可撤销的操作。 */
private sealed interface UndoOp {
    data class Trash(val ids: List<String>) : UndoOp
    data class Rename(val nodeAfter: StorageNode, val oldName: String) : UndoOp
    data class CreateFolder(val node: StorageNode) : UndoOp
    data class Paste(val created: List<PasteCreated>, val move: Boolean) : UndoOp
    data class Zip(val node: StorageNode) : UndoOp
}

/** 递归搜索的一条结果：`entry` 可以直接打开/预览，`relativePath` 相对搜索起点。 */
data class SearchResultItem(
    val entry: Entry,
    val relativePath: String,
    val snippet: String? = null,
)

data class BrowserUiState(
    val placeName: String = "存储位置",
    val placePath: String = "",
    val isVolumesPlace: Boolean = true,
    val entries: List<Entry> = emptyList(),
    /** 当前实际显示的列表：未筛选时等于 [entries]，筛选时是命中项。 */
    val visibleEntries: List<Entry> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val canGoUp: Boolean = false,
    val permissionGranted: Boolean = false,
    val showHidden: Boolean = false,
    val sortOrder: SortOrder = SortOrder(),
    /** 当前文件夹的浏览方式：列表 / 网格 / 照片；每个文件夹单独记住。 */
    val viewMode: ViewMode = ViewMode.LIST,
    val nativeVersion: String = "",
    val selectedKeys: Set<String> = emptySet(),
    val clipboard: Clipboard? = null,
    val busy: BusyState? = null,
    val message: String? = null,
    /** 当前提示是否附带「撤销」操作。 */
    val canUndo: Boolean = false,
    /** 粘贴时等待用户决定的同名冲突；非空时应显示冲突询问框。 */
    val conflict: ConflictPrompt? = null,
    // ── 搜索 / 筛选 ──
    val searchOpen: Boolean = false,
    val query: String = "",
    /** 是否搜索子文件夹；关闭时只在当前目录筛选。 */
    val recursive: Boolean = false,
    /** 全盘索引搜索：跨内部存储 / SD 卡即输即搜，此时 [recursive] 不生效。 */
    val searchGlobal: Boolean = false,
    // ── 全盘索引状态 ──
    val indexReady: Boolean = false,
    val indexCount: Int = 0,
    val indexScanning: Boolean = false,
    val indexScanned: Long = 0,
    val indexLive: Boolean = false,
    val indexRootsLabel: String = "",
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

/**
 * 浏览器状态机：位置栈 + 列目录 + 多选 + 文件操作 + 排序/筛选/递归搜索。
 * 排序与匹配规则来自 arke-core（通过 [ArkeNative]），目录模型仍是统一的 [StorageNode]。
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = StorageRepository(application.applicationContext)
    private val folderPrefs = FolderPrefsStore(application.applicationContext)
    private val backStack = ArrayDeque<Place>()
    private var busyJob: Job? = null
    private var filterJob: Job? = null
    private var searchJob: Job? = null
    private var globalJob: Job? = null
    /** 原生递归搜索是否已启动（用于决定 setQuery 还是 start）。 */
    private var nativeSearchActive = false
    private var nativeSearchRoot: String? = null
    private var nativeSearchHidden: Boolean? = null
    /** 最近一次可撤销的操作（提示条上点「撤销」时执行）。 */
    @Volatile
    private var lastUndo: UndoOp? = null
    /** 同名冲突询问的等待点。 */
    @Volatile
    private var conflictDeferred: CompletableDeferred<ConflictDecision?>? = null
    /** 用户在冲突框勾了「后续同样处理」时记住的选择。 */
    @Volatile
    private var conflictAll: ConflictDecision? = null

    private val _state = MutableStateFlow(
        BrowserUiState(
            permissionGranted = AllFilesAccess.isGranted(application),
            nativeVersion = ArkeNative.version(),
        ),
    )
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    init {
        Thumbnails.init(application.applicationContext)
        seedSamples(repo.appHome())
        backStack.addLast(Place.Volumes)
        refresh()
        ensureIndex()
        startIndexPolling()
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

    private fun currentFolder(): Place.Folder? = backStack.lastOrNull() as? Place.Folder

    fun selectedEntries(): List<Entry> {
        val keys = _state.value.selectedKeys
        return _state.value.visibleEntries.filter { !it.requiresAllFilesAccess && it.node.key in keys }
    }

    /** 从系统设置页或权限弹窗回来时重新检查授权状态；授权变化时重建索引根目录。 */
    fun refreshPermission() {
        val granted = AllFilesAccess.isGranted(getApplication())
        val changed = granted != _state.value.permissionGranted
        _state.update { it.copy(permissionGranted = granted) }
        if (changed) ensureIndex()
    }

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
        clearSearchState()
        backStack.addLast(place)
        refresh()
    }

    fun enter(entry: Entry) {
        val current = backStack.lastOrNull() ?: return
        if (entry.requiresAllFilesAccess && !AllFilesAccess.isGranted(getApplication())) return
        val next = repo.enter(current, entry) ?: return
        clearSearchState()
        backStack.addLast(next)
        refresh()
    }

    fun goUp() {
        if (backStack.size <= 1) return
        clearSearchState()
        backStack.removeLast()
        refresh()
    }

    /** 回到「存储位置」页。 */
    fun goHome() {
        if (backStack.size == 1 && backStack.lastOrNull() is Place.Volumes) return
        clearSearchState()
        backStack.clear()
        backStack.addLast(Place.Volumes)
        refresh()
    }

    fun toggleHidden() {
        _state.update { it.copy(showHidden = !it.showHidden) }
        refresh()
    }

    // ───────────── 排序（arke-core SortSpec） ─────────────

    /** 点列名：同一列翻转方向，换列用该列默认方向，然后重新列目录。 */
    fun setSortColumn(column: SortColumn) {
        _state.update { it.copy(sortOrder = it.sortOrder.toggled(column)) }
        saveCurrentPrefs()
        refresh()
    }

    /** 文件夹与文件一起排 / 文件夹单独成块。 */
    fun toggleMixedSort() {
        _state.update { it.copy(sortOrder = it.sortOrder.copy(mixed = !it.sortOrder.mixed)) }
        saveCurrentPrefs()
        refresh()
    }

    // ───────────── 视图（列表 / 网格 / 照片，每文件夹记忆） ─────────────

    fun setViewMode(mode: ViewMode) {
        if (_state.value.viewMode == mode) return
        _state.update { it.copy(viewMode = mode) }
        saveCurrentPrefs()
    }

    /** 顶栏按钮：列表 ⇄ 网格；照片视图下点它回到列表。 */
    fun toggleViewMode() {
        val next = if (_state.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        setViewMode(next)
    }

    /** 把当前文件夹的视图与排序记下来；「存储位置」页记成默认设置。 */
    private fun saveCurrentPrefs() {
        val s = _state.value
        val node = if (s.isVolumesPlace) null else currentFolder()?.node
        folderPrefs.saveFor(node, s.viewMode, s.sortOrder)
    }

    /** 进入文件夹时恢复它记住的视图与排序（没有则沿上级继承）。 */
    private fun applyPrefsFor(place: Place) {
        val node = (place as? Place.Folder)?.node
        val prefs = folderPrefs.resolve(node)
        _state.update {
            it.copy(
                viewMode = if (place is Place.Volumes) ViewMode.LIST else (prefs.viewMode ?: ViewMode.LIST),
                sortOrder = prefs.sortOrder ?: SortOrder(),
            )
        }
    }

    // ───────────── 搜索与筛选 ─────────────

    fun openSearch() {
        if (_state.value.searchOpen) return
        // 在「存储位置」页打开搜索时默认全盘搜；在文件夹里默认只筛选当前目录。
        val global = _state.value.isVolumesPlace
        _state.update {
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

    fun closeSearch() {
        clearSearchState()
    }

    fun setQuery(text: String) {
        val changed = text != _state.value.query
        _state.update { it.copy(query = text, selectedKeys = if (changed) emptySet() else it.selectedKeys) }
        val s = _state.value
        if (s.query.isBlank()) {
            stopSearchJobs()
            _state.update {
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
            runGlobalSearch(s.query)
            return
        }
        if (s.recursive) {
            startRecursiveSearch(s.query)
        } else {
            stopSearchJobs()
            applyFilter(s.query)
        }
    }

    fun setRecursive(recursive: Boolean) {
        val wasGlobal = _state.value.searchGlobal
        if (_state.value.recursive == recursive && !wasGlobal) return
        _state.update {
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
        val s = _state.value
        if (s.query.isBlank()) {
            stopSearchJobs()
            _state.update { it.copy(visibleEntries = it.entries, similarCount = 0) }
        } else if (s.recursive) {
            startRecursiveSearch(s.query)
        } else {
            stopSearchJobs()
            applyFilter(s.query)
        }
    }

    /** 切换「全盘搜索」：打开后跨全部已索引卷即输即搜，关闭回到当前目录筛选。 */
    fun setGlobal(global: Boolean) {
        if (_state.value.searchGlobal == global) return
        stopSearchJobs()
        _state.update {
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
        val s = _state.value
        if (global) {
            pollIndexStatus()
            if (s.query.isBlank()) {
                _state.update { it.copy(visibleEntries = it.entries) }
            } else {
                runGlobalSearch(s.query)
            }
        } else if (s.query.isBlank()) {
            _state.update { it.copy(visibleEntries = it.entries, similarCount = 0) }
        } else {
            applyFilter(s.query)
        }
    }

    /** 递归搜索结果里点到文件夹：退出搜索并进入该文件夹。 */
    fun openSearchFolder(entry: Entry) {
        if (!entry.isDirectory) return
        clearSearchState()
        backStack.addLast(Place.Folder(entry.node))
        refresh()
    }

    private fun clearSearchState() {
        stopSearchJobs()
        _state.update {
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

    private fun stopSearchJobs() {
        filterJob?.cancel()
        filterJob = null
        searchJob?.cancel()
        searchJob = null
        globalJob?.cancel()
        globalJob = null
        if (nativeSearchActive) {
            nativeSearchActive = false
            nativeSearchRoot = null
            nativeSearchHidden = null
            viewModelScope.launch(Dispatchers.IO) { ArkeNative.searchStop() }
        }
    }

    /** 当前目录筛选：arke-core filter_by_query（异步，避免大目录阻塞输入）。 */
    private fun applyFilter(query: String) {
        filterJob?.cancel()
        val entries = _state.value.entries
        filterJob = viewModelScope.launch {
            delay(50)
            val result = withContext(Dispatchers.Default) { filterEntries(entries, query) }
            val now = _state.value
            if (now.query == query && !now.recursive && now.searchOpen) {
                _state.update { it.copy(visibleEntries = result.entries, similarCount = result.similar) }
            }
        }
    }

    private fun startRecursiveSearch(query: String) {
        filterJob?.cancel()
        searchJob?.cancel()
        val place = currentFolder()
        if (place == null) {
            _state.update { it.copy(searchRunning = false) }
            return
        }
        val node = place.node
        if (node !is LocalNode) {
            startSafSearch(query, node)
            return
        }
        _state.update {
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
        searchJob = viewModelScope.launch {
            delay(80)
            val showHidden = _state.value.showHidden
            val generation = withContext(Dispatchers.IO) {
                if (nativeSearchActive && nativeSearchRoot == root && nativeSearchHidden == showHidden) {
                    ArkeNative.searchSetQuery(query)
                } else {
                    nativeSearchActive = true
                    nativeSearchRoot = root
                    nativeSearchHidden = showHidden
                    ArkeNative.searchStart(root, showHidden, query)
                }
            }
            if (generation < 0) {
                // 原生库不可用：退回当前目录筛选，并提示用户
                nativeSearchActive = false
                _state.update { it.copy(recursive = false, searchRunning = false, message = "原生搜索不可用，已改为只筛选当前文件夹", canUndo = false) }
                applyFilter(query)
                return@launch
            }
            while (isActive) {
                val snap = withContext(Dispatchers.IO) { ArkeNative.searchPoll() } ?: break
                if (snap.generation == generation) {
                    val current = _state.value
                    if (current.query == query && current.recursive && current.searchOpen) {
                        val hits = snap.hits.map { hit ->
                            val file = File(root, hit.rel)
                            val entry = Entry(
                                node = LocalNode(file),
                                name = hit.name,
                                isDirectory = hit.isDir,
                                sizeBytes = if (hit.isDir) null else hit.size,
                                modifiedAt = hit.modifiedAt.takeIf { it > 0 },
                            )
                            SearchResultItem(entry = entry, relativePath = hit.rel, snippet = hit.snippet)
                        }
                        _state.update {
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
    private fun startSafSearch(query: String, rootNode: StorageNode) {
        _state.update {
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
        searchJob = viewModelScope.launch {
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
                    hits += SearchResultItem(entry = entry, relativePath = rel)
                }
                for (child in children) {
                    if (child.isDirectory) {
                        val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                        queue.add(child to rel)
                    }
                }
                val now = _state.value
                if (now.query != query || !now.recursive || !now.searchOpen) return@launch
                _state.update {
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
            val now = _state.value
            if (now.query == query && now.recursive && now.searchOpen) {
                _state.update {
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

    // ───────────── 全盘索引 ─────────────

    /** 确保索引服务覆盖当前授权范围：授权后是内部存储 + 可移除卷，未授权时只有应用专属目录。 */
    fun ensureIndex() {
        if (!ArkeNative.isLoaded) return
        val app = getApplication<Application>()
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
            )
        }
    }

    /** 后台定时刷新索引状态：全盘搜索页里快一些，平时慢一些。 */
    private fun startIndexPolling() {
        if (!ArkeNative.isLoaded) return
        viewModelScope.launch {
            while (isActive) {
                val s = _state.value
                delay(if (s.searchOpen && s.searchGlobal) 500 else 4000)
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
    private fun runGlobalSearch(query: String) {
        filterJob?.cancel()
        searchJob?.cancel()
        globalJob?.cancel()
        if (nativeSearchActive) {
            nativeSearchActive = false
            nativeSearchRoot = null
            nativeSearchHidden = null
            viewModelScope.launch(Dispatchers.IO) { ArkeNative.searchStop() }
        }
        if (queryHasContentTerm(query)) {
            _state.update {
                it.copy(
                    searchHits = emptyList(),
                    searchMatched = 0,
                    searchRunning = false,
                    searchTruncated = false,
                )
            }
            return
        }
        _state.update {
            it.copy(
                searchRunning = true,
                searchHits = emptyList(),
                searchMatched = 0,
                searchTruncated = false,
                searchErrors = 0,
            )
        }
        val showHidden = _state.value.showHidden
        globalJob = viewModelScope.launch {
            delay(60)
            val result = withContext(Dispatchers.Default) {
                ArkeNative.indexQuery(query, GLOBAL_LIMIT, showHidden)
            }
            val now = _state.value
            if (now.query != query || !now.searchGlobal || !now.searchOpen) return@launch
            if (result == null) {
                _state.update {
                    it.copy(searchRunning = false, searchHits = emptyList(), searchMatched = 0)
                }
                return@launch
            }
            val hits = result.hits.map { hit ->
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
            _state.update {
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

    fun toggleSelection(entry: Entry) {
        if (entry.requiresAllFilesAccess) return
        val key = entry.node.key
        _state.update { s ->
            s.copy(selectedKeys = if (key in s.selectedKeys) s.selectedKeys - key else s.selectedKeys + key)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedKeys = emptySet()) }
    }

    fun selectAll() {
        _state.update { s ->
            s.copy(
                selectedKeys = s.visibleEntries
                    .filter { !it.requiresAllFilesAccess }
                    .map { it.node.key }
                    .toSet(),
            )
        }
    }

    // ───────────── 文件操作 ─────────────

    fun createFolder(rawName: String) {
        val folder = currentFolder() ?: return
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
            _state.update { it.copy(selectedKeys = emptySet()) }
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
            _state.update { it.copy(selectedKeys = emptySet()) }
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
        launchBusy("正在移到回收站") {
            val outcome = repo.moveToTrash(
                entries = entries,
                onProgress = { detail -> busyProgress(detail) },
                onBytes = { done, total -> busyBytes(done, total) },
            )
            _state.update { it.copy(selectedKeys = emptySet()) }
            if (outcome.movedIds.isNotEmpty()) lastUndo = UndoOp.Trash(outcome.movedIds)
            when {
                outcome.moved == 0 -> "删除失败：${outcome.failed.firstOrNull() ?: "未知原因"}"
                outcome.failed.isNotEmpty() ->
                    "已把 ${outcome.moved} 项移入回收站，${outcome.failed.size} 项失败：${outcome.failed.first()}"
                else -> "已把 ${outcome.moved} 项移入回收站，点「撤销」可立即还原"
            }
        }
    }

    fun copySelected() = markClipboard(move = false)

    fun moveSelected() = markClipboard(move = true)

    /** 把选中的文件/文件夹压成 zip 放到当前文件夹。 */
    fun compressSelected() {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        val folder = currentFolder() ?: return
        val base = if (entries.size == 1) {
            val name = entries.first().name
            name.substringBeforeLast('.', name).ifBlank { name }
        } else {
            _state.value.placeName.takeIf { it.isNotBlank() && it != "0" } ?: "压缩包"
        }
        val zipName = if (base.endsWith(".zip", ignoreCase = true)) base else "$base.zip"
        launchBusy("正在压缩为 zip") {
            val outcome = ZipCreator.create(entries, folder.node, zipName) { done, total, _ ->
                busyBytes(done, total)
            }
            lastUndo = UndoOp.Zip(outcome.node)
            _state.update { it.copy(selectedKeys = emptySet()) }
            buildString {
                append("已压缩为「${outcome.name}」：${outcome.files} 个文件")
                if (outcome.dirs > 0) append("、${outcome.dirs} 个文件夹")
                if (outcome.bytes > 0) {
                    append("，原始 ${Formatter.formatShortFileSize(getApplication(), outcome.bytes)}")
                }
            }
        }
    }

    private fun markClipboard(move: Boolean) {
        val entries = selectedEntries()
        if (entries.isEmpty()) return
        lastUndo = null
        _state.update {
            it.copy(
                clipboard = Clipboard(entries, move),
                selectedKeys = emptySet(),
                canUndo = false,
                message = if (move) {
                    "已标记 ${entries.size} 项，进入目标文件夹后点「粘贴到此」"
                } else {
                    "已复制 ${entries.size} 项，进入目标文件夹后点「粘贴到此」"
                },
            )
        }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboard = null) }
    }

    fun paste() {
        val clip = _state.value.clipboard ?: return
        val folder = currentFolder()
        if (folder == null) {
            lastUndo = null
            _state.update { it.copy(message = "请先进入目标文件夹再粘贴", clipboard = null, canUndo = false) }
            return
        }
        launchBusy(if (clip.move) "正在移动" else "正在复制") {
            conflictAll = null
            val outcome = repo.paste(
                entries = clip.entries,
                dest = folder.node,
                move = clip.move,
                onProgress = { detail -> busyProgress(detail) },
                onBytes = { done, total -> busyBytes(done, total) },
                onConflict = { entry, existing, index, total ->
                    askConflict(entry, existing, index, total, clip.move)
                },
            )
            conflictDeferred = null
            conflictAll = null
            if (outcome.created.isNotEmpty()) lastUndo = UndoOp.Paste(outcome.created, clip.move)
            if (!outcome.cancelled) _state.update { it.copy(clipboard = null) }
            buildString {
                val verb = if (clip.move) "移动" else "复制"
                append(if (outcome.cancelled) "已取消，" else "")
                append("已${verb} ${outcome.created.size} 项")
                if (outcome.skipped > 0) append("，跳过 ${outcome.skipped} 项")
                if (outcome.failures.isNotEmpty()) {
                    append("，${outcome.failures.size} 项失败：${outcome.failures.first()}")
                }
            }
        }
    }

    /** 由粘贴协程调用：把冲突显示到界面并挂起，等用户回答。 */
    private suspend fun askConflict(
        entry: Entry,
        existing: StorageNode,
        index: Int,
        total: Int,
        move: Boolean,
    ): ConflictDecision? {
        conflictAll?.let { return it }
        val deferred = CompletableDeferred<ConflictDecision?>()
        conflictDeferred = deferred
        _state.update {
            it.copy(conflict = ConflictPrompt(entry.name, move, index, total, existing.isDirectory))
        }
        val decision = deferred.await()
        _state.update { it.copy(conflict = null) }
        return decision
    }

    /** 界面回答同名冲突询问；[decision] 为 null 表示取消剩余项，[applyToAll] 记住选择。 */
    fun answerConflict(decision: ConflictDecision?, applyToAll: Boolean) {
        if (decision != null && applyToAll) conflictAll = decision
        val deferred = conflictDeferred
        conflictDeferred = null
        if (deferred != null && !deferred.isCompleted) deferred.complete(decision)
    }

    /** 撤销最近一次操作（删除/重命名/新建文件夹/粘贴移动）。 */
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

    /** 跑一个带进度弹窗的操作：完成后刷新目录，并把结果通过 Snackbar 报出来。 */
    private fun launchBusy(title: String, block: suspend () -> String) {
        busyJob = viewModelScope.launch {
            lastUndo = null
            conflictAll = null
            _state.update {
                it.copy(busy = BusyState(title), message = null, canUndo = false, conflict = null)
            }
            try {
                val done = block()
                _state.update { it.copy(busy = null, message = done, canUndo = lastUndo != null) }
                refresh()
            } catch (c: CancellationException) {
                conflictDeferred?.complete(null)
                conflictDeferred = null
                lastUndo = null
                _state.update { it.copy(busy = null, message = "操作已取消", canUndo = false, conflict = null) }
                refresh()
            } catch (t: Throwable) {
                conflictDeferred = null
                lastUndo = null
                val reason = t.message ?: t.javaClass.simpleName
                val text = if (t is IOException || t is IllegalStateException || t is IllegalArgumentException) {
                    reason
                } else {
                    "操作失败：$reason"
                }
                _state.update { it.copy(busy = null, message = text, canUndo = false, conflict = null) }
                refresh()
            }
        }
    }

    fun refresh() {
        val place = backStack.lastOrNull() ?: return
        applyPrefsFor(place)
        val snapshot = _state.value
        _state.update {
            it.copy(
                placeName = place.displayName,
                placePath = place.pathLabel,
                isVolumesPlace = place is Place.Volumes,
                loading = true,
                error = null,
                canGoUp = backStack.size > 1,
                selectedKeys = emptySet(),
            )
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    repo.list(place, snapshot.showHidden, snapshot.sortOrder)
                }
            }.onSuccess { entries ->
                _state.update { it.copy(entries = entries, visibleEntries = entries, loading = false, error = null) }
                afterEntriesChanged()
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        entries = emptyList(),
                        visibleEntries = emptyList(),
                        loading = false,
                        error = err.message ?: "读取目录失败",
                    )
                }
            }
        }
    }

    /** 列目录/排序/隐藏开关变化后，把当前的筛选或递归搜索重新对上。 */
    private fun afterEntriesChanged() {
        val s = _state.value
        if (!s.searchOpen || s.query.isBlank()) {
            _state.update { it.copy(visibleEntries = it.entries, similarCount = 0) }
            return
        }
        if (s.searchGlobal) {
            runGlobalSearch(s.query)
        } else if (s.recursive) {
            startRecursiveSearch(s.query)
        } else {
            applyFilter(s.query)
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

    private companion object {
        const val SCAN_LIMIT = 200_000L
        const val HIT_LIMIT = 500

        /** 全盘索引最多收录的条目数：超过后不再进入更深目录，避免把手机存储整个吞掉。 */
        const val INDEX_MAX_ITEMS = 300_000

        /** 全盘搜索一次最多显示多少条命中。 */
        const val GLOBAL_LIMIT = 300
    }
}
