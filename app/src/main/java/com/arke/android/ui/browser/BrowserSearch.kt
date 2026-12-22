package com.arke.android.ui.browser

import androidx.lifecycle.viewModelScope
import com.arke.android.core.files.filterEntries
import com.arke.android.core.files.hasContentTerm
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.Place
import com.arke.android.core.storage.StorageNode
import com.arke.android.nativebridge.ArkeNative
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 递归 / SAF 搜索最多扫描的条目数。 */
private const val SCAN_LIMIT = 200_000L

/** 递归 / SAF 搜索最多返回的命中数。 */
private const val HIT_LIMIT = 500

/** 全盘搜索一次最多显示多少条命中。 */
private const val GLOBAL_LIMIT = 300

// ───────────── 搜索与筛选 ─────────────

internal fun BrowserViewModel.openSearch(paneId: Int = activePaneId()) {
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
            selectionAnchorKey = null,
        )
    }
    if (global) pollIndexStatus()
}

internal fun BrowserViewModel.closeSearch(paneId: Int = activePaneId()) {
    recordQuery(pane(paneId).state.value.query)
    clearSearchState(paneId)
}

/** 键盘上点搜索/回车时记入搜索历史。 */
internal fun BrowserViewModel.submitSearch(paneId: Int = activePaneId()) {
    recordQuery(pane(paneId).state.value.query)
}

internal fun BrowserViewModel.recordQuery(raw: String) {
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

internal fun BrowserViewModel.clearSearchHistory() {
    viewModelScope.launch {
        withContext(Dispatchers.IO) { settings.clearQueries() }
        _state.update { it.copy(searchHistory = emptyList()) }
    }
}

internal fun BrowserViewModel.setQuery(paneId: Int, text: String) {
    val rt = pane(paneId)
    val changed = text != rt.state.value.query
    rt.state.update { it.copy(query = text, selectedKeys = if (changed) emptySet() else it.selectedKeys, selectionAnchorKey = if (changed) null else it.selectionAnchorKey) }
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

internal fun BrowserViewModel.setRecursive(paneId: Int, recursive: Boolean) {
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
internal fun BrowserViewModel.setGlobal(paneId: Int, global: Boolean) {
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
internal fun BrowserViewModel.openSearchFolder(paneId: Int, entry: Entry) {
    if (!entry.isDirectory) return
    val rt = pane(paneId)
    recordQuery(rt.state.value.query)
    clearSearchState(paneId)
    rt.backStack.addLast(Place.Folder(entry.node))
    refresh(paneId)
}

internal fun BrowserViewModel.clearSearchState(paneId: Int) {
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
            selectionAnchorKey = null,
        )
    }
}

internal fun BrowserViewModel.stopPaneJobs(rt: PaneRuntime) {
    rt.listJob?.cancel()
    rt.listJob = null
    stopSearchJobs(rt)
}

internal fun BrowserViewModel.stopSearchJobs(rt: PaneRuntime) {
    rt.filterJob?.cancel()
    rt.filterJob = null
    rt.searchJob?.cancel()
    rt.searchJob = null
    rt.globalJob?.cancel()
    rt.globalJob = null
    stopNativeSearchIn(rt)
}

internal fun BrowserViewModel.stopNativeSearchIn(rt: PaneRuntime) {
    if (rt.nativeSearchActive) {
        rt.nativeSearchActive = false
        rt.nativeSearchRoot = null
        rt.nativeSearchHidden = null
        if (nativeSearchPane == rt.id) nativeSearchPane = null
        viewModelScope.launch(Dispatchers.IO) { ArkeNative.searchStop() }
    }
}

/** 当前目录筛选：arke-core filter_by_query（异步，避免大目录阻塞输入）。 */
internal fun BrowserViewModel.applyFilter(paneId: Int, query: String) {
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

internal fun BrowserViewModel.startRecursiveSearch(paneId: Int, query: String) {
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
internal fun BrowserViewModel.startSafSearch(paneId: Int, query: String, rootNode: StorageNode) {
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

/**
 * 全盘搜索：走持久索引，只按名称与 ext:/size:/dm:/type: 等条件匹配，不读文件内容。
 * 查询在 Dispatchers.Default 上执行，输入变化时取消上一次。
 */
internal fun BrowserViewModel.runGlobalSearch(paneId: Int, query: String) {
    val rt = pane(paneId)
    rt.filterJob?.cancel()
    rt.searchJob?.cancel()
    rt.globalJob?.cancel()
    stopNativeSearchIn(rt)
    if (hasContentTerm(query)) {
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

/** 列目录/排序/隐藏开关变化后，把当前的筛选或递归搜索重新对上。 */
internal fun BrowserViewModel.afterEntriesChanged(paneId: Int) {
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
