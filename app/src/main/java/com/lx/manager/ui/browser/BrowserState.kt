package com.lx.manager.ui.browser

import com.lx.manager.core.files.SortOrder
import com.lx.manager.core.prefs.EntryRef
import com.lx.manager.core.prefs.PlaceRef
import com.lx.manager.core.remote.RemoteConnection
import com.lx.manager.core.prefs.ViewMode
import com.lx.manager.core.storage.Entry
import com.lx.manager.core.storage.Place
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    /** 多选范围选择的锚点（上一次选中/滑选到的条目 key）；退出多选或刷新时清空。 */
    val selectionAnchorKey: String? = null,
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
    // ── 收藏置顶 / 暂存架 ──
    val pinned: List<EntryRef> = emptyList(),
    val shelf: List<EntryRef> = emptyList(),
    // ── 网络位置 ──
    /** 已保存的连接（存储位置页与「网络位置」管理弹框共用）。 */
    val remoteConnections: List<RemoteConnection> = emptyList(),
    /** 当前等待用户回答的连接问题（密码 / 主机指纹 / 明文确认）；null 表示没有。 */
    val remotePrompt: RemotePrompt? = null,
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
internal class PaneRuntime(val id: Int) {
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

internal data class TabData(val id: Int, val paneIds: MutableList<Int>)

/** 索引状态的简短描述，首页卡片与全盘搜索页共用。 */
internal fun indexStatusLine(state: BrowserUiState): String = when {
    state.indexScanning && state.indexReady -> "已索引 ${state.indexCount} 项 · 正在更新…"
    state.indexScanning -> "正在建立索引 · 已扫描 ${state.indexScanned} 项"
    state.indexReady && state.indexPartial ->
        "已索引 ${state.indexCount} 项 · 部分文件夹未实时监听，新文件可点「重建索引」"
    state.indexReady -> "已索引 ${state.indexCount} 项"
    else -> "索引准备中…"
}
