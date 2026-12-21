package com.arke.android.ui.browser

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.arke.android.core.AllFilesAccess
import com.arke.android.core.AppSettings
import com.arke.android.core.Entry
import com.arke.android.core.FileKind
import com.arke.android.core.LocalNode
import com.arke.android.core.PdfReaderChoice
import com.arke.android.core.SafNode
import com.arke.android.core.SortColumn
import com.arke.android.core.StorageNode
import com.arke.android.core.Thumbnails
import com.arke.android.core.ViewMode
import com.arke.android.core.fileKindOf
import com.arke.android.core.isImageFile
import com.arke.android.core.isVideoFile
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskStatus
import com.arke.android.R
import com.arke.android.ui.icons.ArkeEntryIcon
import com.arke.android.ui.tasks.TaskStrip
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeCard
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private val PREVIEWABLE_EXTENSIONS = setOf("md", "markdown", "txt")

internal fun isTextPreviewable(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in PREVIEWABLE_EXTENSIONS

/** 索引状态的简短描述，首页卡片与全盘搜索页共用。 */
internal fun indexStatusLine(state: BrowserUiState): String = when {
    state.indexScanning && state.indexReady -> "已索引 ${state.indexCount} 项 · 正在更新…"
    state.indexScanning -> "正在建立索引 · 已扫描 ${state.indexScanned} 项"
    state.indexReady && state.indexPartial ->
        "已索引 ${state.indexCount} 项 · 部分文件夹未实时监听，新文件可点「重建索引」"
    state.indexReady -> "已索引 ${state.indexCount} 项"
    else -> "索引准备中…"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onPreview: (Entry) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTasks: () -> Unit,
) {
    val context = LocalContext.current
    val c = Arke.colors
    val ui by viewModel.state.collectAsState()
    val activePaneId = ui.activePaneId
    val activeState by viewModel.paneFlow(activePaneId).collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val taskManager = remember { TaskManager.get(context) }
    val tasks by taskManager.tasks.collectAsState()
    val interruptedNotice by taskManager.interruptedNotice.collectAsState()
    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }
    val activeTask = tasks.firstOrNull {
        it.status == TaskStatus.RUNNING || it.status == TaskStatus.WAITING_CONFLICT
    } ?: tasks.firstOrNull { it.status == TaskStatus.QUEUED }
    val queuedTaskCount = tasks.count { it.status == TaskStatus.QUEUED }
    var showAbout by remember { mutableStateOf(false) }
    var showPlaces by remember { mutableStateOf(false) }
    var jumpPaneId by remember { mutableStateOf<Int?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Entry?>(null) }
    var batchTargets by remember { mutableStateOf<BatchTargets?>(null) }
    var propertiesTarget by remember { mutableStateOf<Entry?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val selectedEntries = remember(activeState.visibleEntries, activeState.selectedKeys) {
        activeState.visibleEntries.filter { !it.requiresAllFilesAccess && it.node.key in activeState.selectedKeys }
    }

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { viewModel.refreshPermission() }

    /** Android 11+ 跳到系统「所有文件访问权限」设置页；Android 8–10 弹运行时权限。 */
    fun requestAllFilesAccess() {
        val legacy = AllFilesAccess.legacyRuntimePermissions()
        if (legacy.isNotEmpty()) {
            legacyPermissionLauncher.launch(legacy)
            return
        }
        runCatching { context.startActivity(AllFilesAccess.settingsIntent(context)) }
            .onFailure {
                runCatching { context.startActivity(AllFilesAccess.allFilesListIntent()) }
            }
    }

    fun shareUriOf(node: StorageNode): Uri? = when (node) {
        is LocalNode -> runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", node.file)
        }.getOrNull()

        is SafNode -> node.doc.uri
    }

    fun shareEntries(entries: List<Entry>) {
        val files = entries.filter { !it.isDirectory }
        if (files.isEmpty()) {
            scope.launch { snackbarHostState.showSnackbar("文件夹暂不支持分享，请选择文件") }
            return
        }
        val uris = files.mapNotNull { shareUriOf(it.node) }
        if (uris.isEmpty()) {
            scope.launch { snackbarHostState.showSnackbar("无法生成分享链接") }
            return
        }
        val intent = Intent().apply {
            action = if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE
            type = "*/*"
            if (uris.size == 1) {
                putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, "files", uris[0]).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "分享 ${files.size} 项"))
        }.onFailure { err ->
            scope.launch { snackbarHostState.showSnackbar("无法分享：${err.message ?: "没有可用应用"}") }
        }
    }

    fun openWith(entry: Entry) {
        val uri = shareUriOf(entry.node)
        if (uri == null) {
            scope.launch { snackbarHostState.showSnackbar("无法生成文件链接") }
            return
        }
        val ext = entry.name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "用其他应用打开"))
        }.onFailure { err ->
            scope.launch { snackbarHostState.showSnackbar("找不到能打开它的应用：${err.message.orEmpty()}") }
        }
    }

    // 从系统设置页返回时重新检查授权状态
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshPermission()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val treePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) viewModel.openTree(uri) }

    LaunchedEffect(interruptedNotice) {
        if (interruptedNotice > 0) {
            snackbarHostState.showSnackbar(
                "上次有 $interruptedNotice 个任务在完成前被中断，可在「更多 → 任务」里查看",
            )
            taskManager.consumeInterruptedNotice()
        }
    }

    val hasActiveTasks = tasks.any { it.status.isActive }
    LaunchedEffect(hasActiveTasks) {
        if (hasActiveTasks && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(ui.message, ui.canUndo) {
        val message = ui.message
        if (message != null) {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (ui.canUndo) "撤销" else null,
                duration = if (ui.canUndo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && ui.canUndo) viewModel.undoLast()
            viewModel.consumeMessage()
        }
    }

    val activeHasSelection = activeState.selectedKeys.isNotEmpty()
    BackHandler(enabled = activeState.searchOpen) { viewModel.closeSearch(activePaneId) }
    BackHandler(enabled = !activeState.searchOpen && activeHasSelection) { viewModel.clearSelection(activePaneId) }
    BackHandler(enabled = !activeState.searchOpen && !activeHasSelection && activeState.canGoUp) {
        viewModel.goUp(activePaneId)
    }

    Scaffold(
        containerColor = c.ground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (!ui.dualMode && activeState.searchOpen) {
                SearchTopBar(
                    query = activeState.query,
                    placeholder = if (activeState.searchGlobal) "全盘搜索（即输即搜）" else "搜索当前文件夹",
                    onQueryChange = { viewModel.setQuery(activePaneId, it) },
                    onSubmit = { viewModel.submitSearch(activePaneId) },
                    onClose = { viewModel.closeSearch(activePaneId) },
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = c.ground,
                        titleContentColor = c.ink,
                        navigationIconContentColor = c.ink,
                        actionIconContentColor = c.ink,
                    ),
                    navigationIcon = {
                        when {
                            activeHasSelection -> IconButton(onClick = { viewModel.clearSelection(activePaneId) }) {
                                Icon(painterResource(R.drawable.ic_arke_close), contentDescription = "退出多选", tint = c.ink)
                            }

                            activeState.canGoUp -> IconButton(onClick = { viewModel.goUp(activePaneId) }) {
                                Icon(painterResource(R.drawable.ic_arke_arrow_left), contentDescription = "返回上级", tint = c.ink)
                            }
                        }
                    },
                    title = {
                        if (activeHasSelection) {
                            Text(
                                text = "已选 ${selectedEntries.size} 项",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.ink,
                            )
                        } else {
                            Column(
                                modifier = Modifier.clickable {
                                    if (!activeState.isVolumesPlace) jumpPaneId = activePaneId
                                },
                            ) {
                                Text(
                                    text = activeState.placeName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = c.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = activeState.placePath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.MiddleEllipsis,
                                )
                            }
                        }
                    },
                    actions = {
                        if (activeHasSelection) {
                            IconButton(onClick = { viewModel.selectAll(activePaneId) }) {
                                Icon(Icons.Filled.SelectAll, contentDescription = "全选")
                            }
                        } else {
                            IconButton(onClick = { viewModel.openSearch(activePaneId) }) {
                                Icon(painterResource(R.drawable.ic_arke_search), contentDescription = "搜索", tint = c.ink)
                            }
                            if (!ui.dualMode) {
                                IconButton(onClick = { showPlaces = true }) {
                                    Icon(painterResource(R.drawable.ic_arke_pin), contentDescription = "书签与最近", tint = c.ink)
                                }
                                if (!activeState.isVolumesPlace) {
                                    IconButton(onClick = { viewModel.goHome(activePaneId) }) {
                                        Icon(Icons.Filled.Home, contentDescription = "存储位置")
                                    }
                                }
                            }
                            IconButton(onClick = { viewModel.refreshActiveTab() }) {
                                Icon(painterResource(R.drawable.ic_arke_refresh), contentDescription = "刷新", tint = c.ink)
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(painterResource(R.drawable.ic_arke_more), contentDescription = "更多", tint = c.ink)
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("新建标签页") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_arke_plus), contentDescription = null, tint = c.ink) },
                                        onClick = {
                                            menuOpen = false
                                            viewModel.addTab()
                                        },
                                    )
                                    if (!activeState.isVolumesPlace) {
                                        DropdownMenuItem(
                                            text = { Text("新建文件夹") },
                                            leadingIcon = { Icon(painterResource(R.drawable.ic_arke_folder_plus), contentDescription = null, tint = c.ink) },
                                            onClick = {
                                                menuOpen = false
                                                showNewFolder = true
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("打开授权文件夹…") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_arke_folder), contentDescription = null, tint = c.ink) },
                                        onClick = {
                                            menuOpen = false
                                            treePicker.launch(null)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("跳转路径…") },
                                        onClick = {
                                            menuOpen = false
                                            jumpPaneId = activePaneId
                                        },
                                    )
                                    if (!activeState.isVolumesPlace) {
                                        DropdownMenuItem(
                                            text = { Text("回到存储位置") },
                                            leadingIcon = { Icon(painterResource(R.drawable.ic_arke_drive), contentDescription = null, tint = c.ink) },
                                            onClick = {
                                                menuOpen = false
                                                viewModel.goHome(activePaneId)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("书签与最近…") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_arke_pin), contentDescription = null, tint = c.ink) },
                                        onClick = {
                                            menuOpen = false
                                            showPlaces = true
                                        },
                                    )
                                    if (!activeState.isVolumesPlace) {
                                        DropdownMenuItem(
                                            text = { Text("添加书签") },
                                            onClick = {
                                                menuOpen = false
                                                viewModel.addBookmarkCurrent(activePaneId)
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
                                                menuOpen = false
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
                                            menuOpen = false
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
                                            val activeCount = tasks.count { it.status.isActive }
                                            if (activeCount > 0) {
                                                Text(
                                                    text = "$activeCount 进行中",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = c.signal,
                                                )
                                            }
                                        },
                                        onClick = {
                                            menuOpen = false
                                            onOpenTasks()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("回收站") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_arke_trash), contentDescription = null, tint = c.ink) },
                                        onClick = {
                                            menuOpen = false
                                            onOpenTrash()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("设置") },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_arke_settings), contentDescription = null, tint = c.ink) },
                                        onClick = {
                                            menuOpen = false
                                            onOpenSettings()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("关于") },
                                        onClick = {
                                            menuOpen = false
                                            showAbout = true
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            when {
                activeHasSelection -> SelectionBar(
                    singleSelected = selectedEntries.size == 1,
                    dualMode = ui.dualMode && viewModel.otherPaneOf(activePaneId) != null,
                    onCopy = viewModel::copySelected,
                    onMove = viewModel::moveSelected,
                    onCopyOther = viewModel::copySelectedToOtherPane,
                    onMoveOther = viewModel::moveSelectedToOtherPane,
                    onRename = {
                        if (selectedEntries.size == 1) {
                            renameTarget = selectedEntries.first()
                        } else if (selectedEntries.size > 1) {
                            val keys = activeState.selectedKeys
                            batchTargets = BatchTargets(
                                entries = selectedEntries,
                                reservedNames = activeState.entries
                                    .filter { it.node.key !in keys }
                                    .map { it.name }
                                    .toSet(),
                            )
                        }
                    },
                    onDelete = { confirmDelete = true },
                    onShare = { shareEntries(selectedEntries) },
                    onCompress = viewModel::compressSelected,
                    onProperties = { propertiesTarget = selectedEntries.firstOrNull() },
                )

                !activeState.searchOpen && ui.clipboard != null -> ClipboardBar(
                    clipboard = ui.clipboard!!,
                    canPaste = !activeState.isVolumesPlace,
                    onPaste = viewModel::paste,
                    onClear = viewModel::clearClipboard,
                )
            }
        },
        floatingActionButton = {
            if (!ui.dualMode && !activeState.isVolumesPlace && !activeState.searchOpen &&
                !activeHasSelection && ui.clipboard == null
            ) {
                FloatingActionButton(
                    onClick = { showNewFolder = true },
                    modifier = Modifier.navigationBarsPadding(),
                    shape = RoundedCornerShape(12.dp),
                    containerColor = c.signal,
                    contentColor = c.onSignal,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_folder_plus),
                        contentDescription = "新建文件夹",
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            activeTask?.let { task ->
                TaskStrip(
                    task = task,
                    queued = queuedTaskCount,
                    onClick = onOpenTasks,
                )
            }
            TabStrip(
                tabs = ui.tabs,
                activeTabId = ui.activeTabId,
                dualMode = ui.dualMode,
                onSelect = viewModel::selectTab,
                onClose = viewModel::closeTab,
                onAdd = viewModel::addTab,
                onToggleDual = { viewModel.setDualMode(!ui.dualMode) },
            )
            val activeTab = ui.tabs.firstOrNull { it.id == ui.activeTabId }
            val paneIds = activeTab?.paneIds?.let { ids ->
                if (ui.dualMode) ids.take(2) else ids.take(1)
            }.orEmpty()
            if (paneIds.size >= 2) {
                val first = paneIds[0]
                val second = paneIds[1]
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    if (maxWidth >= 600.dp) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            PaneHost(
                                viewModel = viewModel,
                                ui = ui,
                                paneId = first,
                                active = first == activePaneId,
                                dualPane = true,
                                onPreview = onPreview,
                                onRequestJump = { jumpPaneId = it },
                                onRequestPermission = { requestAllFilesAccess() },
                                onOpenWith = { openWith(it) },
                                snackbarHostState = snackbarHostState,
                                modifier = Modifier.weight(1f),
                            )
                            VerticalDivider()
                            PaneHost(
                                viewModel = viewModel,
                                ui = ui,
                                paneId = second,
                                active = second == activePaneId,
                                dualPane = true,
                                onPreview = onPreview,
                                onRequestJump = { jumpPaneId = it },
                                onRequestPermission = { requestAllFilesAccess() },
                                onOpenWith = { openWith(it) },
                                snackbarHostState = snackbarHostState,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            PaneHost(
                                viewModel = viewModel,
                                ui = ui,
                                paneId = first,
                                active = first == activePaneId,
                                dualPane = true,
                                onPreview = onPreview,
                                onRequestJump = { jumpPaneId = it },
                                onRequestPermission = { requestAllFilesAccess() },
                                onOpenWith = { openWith(it) },
                                snackbarHostState = snackbarHostState,
                                modifier = Modifier.weight(1f),
                            )
                            HorizontalDivider()
                            PaneHost(
                                viewModel = viewModel,
                                ui = ui,
                                paneId = second,
                                active = second == activePaneId,
                                dualPane = true,
                                onPreview = onPreview,
                                onRequestJump = { jumpPaneId = it },
                                onRequestPermission = { requestAllFilesAccess() },
                                onOpenWith = { openWith(it) },
                                snackbarHostState = snackbarHostState,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            } else {
                paneIds.firstOrNull()?.let { paneId ->
                    PaneHost(
                        viewModel = viewModel,
                        ui = ui,
                        paneId = paneId,
                        active = true,
                        dualPane = false,
                        onPreview = onPreview,
                        onRequestJump = { jumpPaneId = it },
                        onRequestPermission = { requestAllFilesAccess() },
                        onOpenWith = { openWith(it) },
                        snackbarHostState = snackbarHostState,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showNewFolder) {
        NameDialog(
            title = "新建文件夹",
            initialName = "新建文件夹",
            confirmLabel = "创建",
            onDismiss = { showNewFolder = false },
            onConfirm = { name ->
                showNewFolder = false
                viewModel.createFolder(name)
            },
        )
    }

    renameTarget?.let { target ->
        NameDialog(
            title = "重命名",
            initialName = target.name,
            confirmLabel = "确定",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                viewModel.rename(target, name)
            },
        )
    }

    if (confirmDelete) {
        ArkeDialog(
            onDismissRequest = { confirmDelete = false },
            title = "移到回收站？",
            subtitle = "将把选中的 ${selectedEntries.size} 项移到回收站。删除后可在提示条点「撤销」立即还原，也可在右上角菜单的「回收站」里找回。",
            buttons = {
                ArkeTextButton("取消", onClick = { confirmDelete = false })
                ArkePrimaryButton(
                    text = "移到回收站",
                    danger = true,
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteSelected()
                    },
                )
            },
        )
    }

    ui.busy?.let { busy ->
        BusyDialog(busy = busy, onCancel = viewModel::cancelBusy)
    }

    batchTargets?.let { targets ->
        BatchRenameDialog(
            entries = targets.entries,
            reservedNames = targets.reservedNames,
            onDismiss = { batchTargets = null },
            onConfirm = { plan ->
                batchTargets = null
                viewModel.batchRename(plan)
            },
        )
    }

    propertiesTarget?.let { target ->
        PropertiesDialog(
            entry = target,
            viewModel = viewModel,
            onDismiss = { propertiesTarget = null },
        )
    }

    if (showAbout) {
        AboutDialog(nativeVersion = ui.nativeVersion, onDismiss = { showAbout = false })
    }

    if (showPlaces) {
        PlacesSheet(
            bookmarks = ui.bookmarks,
            recents = ui.recents,
            describe = viewModel::describeRef,
            canBookmarkCurrent = !activeState.isVolumesPlace,
            onAddCurrent = { viewModel.addBookmarkCurrent(activePaneId) },
            onOpen = { ref ->
                viewModel.openRef(activePaneId, ref)
                showPlaces = false
            },
            onPin = { ref -> viewModel.addBookmark(ref) },
            onRemoveBookmark = viewModel::removeBookmark,
            onClearRecents = viewModel::clearRecents,
            onDismiss = { showPlaces = false },
        )
    }

    jumpPaneId?.let { paneId ->
        val paneState = viewModel.paneFlow(paneId).value
        PathJumpDialog(
            initialText = if (paneState.isVolumesPlace || paneState.placePath.startsWith("SAF")) "" else paneState.placePath,
            currentLocation = paneState.placePath,
            onDismiss = { jumpPaneId = null },
            onSubmit = { input -> viewModel.jumpToPath(paneId, input) },
        )
    }
}

/** 一个浏览栏的主体：列目录 / 搜索 / 双栏标题条都在这里，各栏状态互相独立。 */
@Composable
private fun PaneHost(
    viewModel: BrowserViewModel,
    ui: BrowserUiState,
    paneId: Int,
    active: Boolean,
    dualPane: Boolean,
    onPreview: (Entry) -> Unit,
    onRequestJump: (Int) -> Unit,
    onRequestPermission: () -> Unit,
    onOpenWith: (Entry) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val ps by viewModel.paneFlow(paneId).collectAsState()
    val scope = rememberCoroutineScope()
    val c = Arke.colors

    fun showUnsupported(entry: Entry) {
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "暂不支持预览 .${entry.name.substringAfterLast('.', "未知")}",
                actionLabel = "用其他应用打开",
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) onOpenWith(entry)
        }
    }

    fun handleClick(entry: Entry) {
        if (!active) viewModel.selectPane(paneId)
        when {
            ps.selectedKeys.isNotEmpty() -> viewModel.toggleSelection(paneId, entry)

            entry.isDirectory -> {
                if (entry.requiresAllFilesAccess && !ui.permissionGranted) {
                    scope.launch {
                        snackbarHostState.showSnackbar("需要先授予「所有文件访问」权限")
                    }
                    onRequestPermission()
                } else {
                    viewModel.enter(paneId, entry)
                }
            }

            fileKindOf(entry.name) != FileKind.UNKNOWN -> onPreview(entry)

            else -> showUnsupported(entry)
        }
    }

    fun handleSearchHit(item: SearchResultItem) {
        if (!active) viewModel.selectPane(paneId)
        val entry = item.entry
        if (entry.isDirectory) {
            viewModel.openSearchFolder(paneId, entry)
            return
        }
        if (fileKindOf(entry.name) != FileKind.UNKNOWN) {
            viewModel.submitSearch(paneId)
            onPreview(entry)
            return
        }
        showUnsupported(entry)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (dualPane && active) c.activePaper else c.paper,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (dualPane) {
                PaneHeader(
                    state = ps,
                    active = active,
                    onActivate = { viewModel.selectPane(paneId) },
                    onJump = {
                        viewModel.selectPane(paneId)
                        onRequestJump(paneId)
                    },
                )
            }
            if (ps.searchOpen && dualPane) {
                PaneSearchBar(
                    query = ps.query,
                    placeholder = if (ps.searchGlobal) "全盘搜索（即输即搜）" else "搜索当前文件夹",
                    onQueryChange = { viewModel.setQuery(paneId, it) },
                    onSubmit = { viewModel.submitSearch(paneId) },
                    onClose = { viewModel.closeSearch(paneId) },
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    ps.loading -> CircularProgressIndicator(
                        color = c.signal,
                        modifier = Modifier.align(Alignment.Center),
                    )

                    ps.error != null -> ErrorState(
                        message = ps.error.orEmpty(),
                        onRetry = { viewModel.refresh(paneId) },
                        modifier = Modifier.align(Alignment.Center),
                    )

                    ps.searchOpen -> SearchPane(
                        state = ps,
                        ui = ui,
                        viewModel = viewModel,
                        paneId = paneId,
                        onEntryClick = ::handleClick,
                        onSearchHitClick = ::handleSearchHit,
                        modifier = Modifier.fillMaxSize(),
                    )

                    ps.entries.isEmpty() -> EmptyState(Modifier.align(Alignment.Center))

                    else -> Column(modifier = Modifier.fillMaxSize()) {
                        if (ps.isVolumesPlace && !ui.permissionGranted) {
                            PermissionCard(onGrant = onRequestPermission)
                        }
                        if (ps.isVolumesPlace) {
                            GlobalSearchCard(state = ui, onClick = { viewModel.openSearch(paneId) })
                        }
                        val effectiveView = if (ps.isVolumesPlace) ViewMode.LIST else ps.viewMode
                        val onEntryLongClick: (Entry) -> Unit = { entry ->
                            if (!entry.requiresAllFilesAccess && !ps.isVolumesPlace) {
                                if (!active) viewModel.selectPane(paneId)
                                viewModel.toggleSelection(paneId, entry)
                            }
                        }
                        when (effectiveView) {
                            ViewMode.LIST -> EntryList(
                                entries = ps.entries,
                                selectedKeys = ps.selectedKeys,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = ::handleClick,
                                onLongClick = onEntryLongClick,
                            )

                            ViewMode.GRID -> EntryGrid(
                                entries = ps.entries,
                                selectedKeys = ps.selectedKeys,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = ::handleClick,
                                onLongClick = onEntryLongClick,
                            )

                            ViewMode.PHOTO -> PhotoGrid(
                                entries = ps.entries,
                                selectedKeys = ps.selectedKeys,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = ::handleClick,
                                onLongClick = onEntryLongClick,
                            )
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun PermissionCard(onGrant: () -> Unit, modifier: Modifier = Modifier) {
    val c = Arke.colors
    ArkeCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_drive),
                    contentDescription = null,
                    tint = c.signal,
                    modifier = Modifier.size(20.dp),
                )
                Text("需要「所有文件访问」权限", style = MaterialTheme.typography.titleSmall, color = c.ink)
            }
            Text(
                text = "授权后才能浏览、修改内部存储和 SD 卡里的文件；应用专属目录不需要这个权限。\n" +
                    "点「去授权」打开系统设置页，打开开关后返回本页自动生效。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            ArkePrimaryButton(text = "去授权", onClick = onGrant)
        }
    }
}

@Composable
private fun GlobalSearchCard(state: BrowserUiState, onClick: () -> Unit) {
    val c = Arke.colors
    val roots = state.indexRootsLabel.ifEmpty { "本机存储" }
    ArkeCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_search),
                contentDescription = null,
                tint = c.signal,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("全盘搜索", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Text(
                    text = "在${roots}里即输即搜 · ${indexStatusLine(state)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_arke_chevron_right),
                contentDescription = null,
                tint = c.subtle,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
internal fun EntryList(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    active: Boolean = true,
) {
    val tokens = remember(highlightQuery) { highlightQuery?.let { highlightTokens(it) }.orEmpty() }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
    ) {
        itemsIndexed(entries, key = { index, entry -> "${entry.name}#$index" }) { _, entry ->
            EntryRow(
                entry = entry,
                selected = entry.node.key in selectedKeys,
                active = active,
                highlightTokens = tokens,
                onClick = { onClick(entry) },
                onLongClick = { onLongClick(entry) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: Entry,
    selected: Boolean,
    active: Boolean,
    highlightTokens: List<String>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = Arke.colors
    val highlightColor = c.signal
    val nameText = remember(entry.name, highlightTokens, highlightColor) {
        buildHighlighted(entry.name, highlightTokens, highlightColor)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.listSelection(active) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (canThumbnail(entry, folders = false)) {
                EntryThumb(
                    entry = entry,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
            } else {
                ArkeEntryIcon(entry = entry, size = 30.dp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = nameText,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            (entry.subtitle ?: entrySubtitle(entry))?.let { subtitle ->
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arke_check),
                contentDescription = "已选中",
                tint = c.signal,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 该条目能否生成缩略图：图片、视频、PDF，以及网格里的文件夹（内部图片拼图）。 */
internal fun canThumbnail(entry: Entry, folders: Boolean): Boolean = when {
    entry.isDirectory -> folders
    isImageFile(entry.name) || isVideoFile(entry.name) -> true
    fileKindOf(entry.name) == FileKind.PDF -> true
    else -> false
}

@Composable
private fun EntryGrid(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    active: Boolean,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 102.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        gridItemsIndexed(entries, key = { index, entry -> "${entry.node.key}#$index" }) { _, entry ->
            GridTile(
                entry = entry,
                selected = entry.node.key in selectedKeys,
                active = active,
                onClick = { onClick(entry) },
                onLongClick = { onLongClick(entry) },
            )
        }
    }
}

private data class PhotoSection(val title: String, val entries: List<Entry>)

/** 照片视图按月分组：新月份在前，组内保持修改时间倒序。 */
private fun photoSections(entries: List<Entry>): List<PhotoSection> {
    if (entries.isEmpty()) return emptyList()
    val format = SimpleDateFormat("yyyy年M月", Locale.getDefault())
    val sorted = entries.sortedByDescending { it.modifiedAt ?: 0L }
    val out = mutableListOf<PhotoSection>()
    var index = 0
    while (index < sorted.size) {
        val anchor = sorted[index].modifiedAt ?: 0L
        val start = Calendar.getInstance().apply { timeInMillis = anchor }
        val group = mutableListOf<Entry>()
        var next = index
        while (next < sorted.size) {
            val time = sorted[next].modifiedAt ?: 0L
            val cal = Calendar.getInstance().apply { timeInMillis = time }
            if (cal.get(Calendar.YEAR) != start.get(Calendar.YEAR) ||
                cal.get(Calendar.MONTH) != start.get(Calendar.MONTH)
            ) break
            group += sorted[next]
            next++
        }
        val title = if (anchor > 0L) format.format(Date(anchor)) else "更早"
        out += PhotoSection(title, group)
        index = next
    }
    return out
}

@Composable
private fun PhotoGrid(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    active: Boolean,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    val sections = remember(entries) { photoSections(entries) }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            item(
                key = "header:$sectionIndex:${section.title}",
                span = StaggeredGridItemSpan.FullLine,
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.ink,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${section.entries.size} 项",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = c.muted,
                    )
                }
            }
            staggeredItems(
                items = section.entries,
                key = { "${it.node.key}#${it.name}" },
            ) { entry ->
                val ratio by produceState(
                    initialValue = Thumbnails.peekAspectRatio(entry.node) ?: 1f,
                    key1 = entry.node.key,
                    key2 = entry.sizeBytes,
                ) {
                    if (!entry.isDirectory) {
                        Thumbnails.aspectRatio(entry.node)?.let { value = it }
                    }
                }
                GridTile(
                    entry = entry,
                    selected = entry.node.key in selectedKeys,
                    active = active,
                    onClick = { onClick(entry) },
                    onLongClick = { onLongClick(entry) },
                    tileAspect = ratio,
                    fit = true,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridTile(
    entry: Entry,
    selected: Boolean,
    active: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    tileAspect: Float? = null,
    fit: Boolean = false,
) {
    val c = Arke.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.listSelection(active) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(tileAspect ?: 1f)
                .clip(RoundedCornerShape(if (tileAspect != null) 4.dp else 6.dp))
                .background(if (selected) c.signalWash else c.wash),
            contentAlignment = Alignment.Center,
        ) {
            if (canThumbnail(entry, folders = true)) {
                EntryThumb(
                    entry = entry,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                    folders = true,
                    large = true,
                    iconSize = 46.dp,
                )
            } else {
                ArkeEntryIcon(
                    entry = entry,
                    size = if (tileAspect != null) 44.dp else 46.dp,
                    large = true,
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(c.signal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_check),
                        contentDescription = "已选中",
                        tint = c.onSignal,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        if (tileAspect == null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
internal fun EntryThumb(
    entry: Entry,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    folders: Boolean = false,
    large: Boolean = false,
    iconSize: Dp = 30.dp,
) {
    val bitmap by produceState(
        initialValue = Thumbnails.peek(entry.node),
        key1 = entry.node.key,
        key2 = "${entry.sizeBytes}:${entry.modifiedAt}",
    ) {
        if (value == null && canThumbnail(entry, folders)) {
            value = Thumbnails.loadThumbnail(entry.node, targetPx = 256)
        }
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ArkeEntryIcon(entry = entry, size = iconSize, large = large)
        }
    }
}



@Composable
internal fun entrySubtitle(entry: Entry): String? {
    val context = LocalContext.current
    if (entry.isDirectory) return null
    return remember(entry) {
        val parts = buildList {
            entry.sizeBytes?.let { add(Formatter.formatShortFileSize(context, it)) }
            entry.modifiedAt?.let {
                add(DateFormat.getMediumDateFormat(context).format(Date(it)))
            }
        }
        parts.joinToString(" · ").takeIf { it.isNotEmpty() }
    }
}

@Composable
private fun SelectionBar(
    singleSelected: Boolean,
    dualMode: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onCopyOther: () -> Unit,
    onMoveOther: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
) {
    val c = Arke.colors
    Surface(color = c.ground) {
        Column {
            ArkeHairline()
            val base = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp)
            if (dualMode) {
                Row(modifier = base.horizontalScroll(rememberScrollState())) {
                    SelectionAction("复制", R.drawable.ic_arke_copy, onClick = onCopy, modifier = Modifier.width(72.dp))
                    SelectionAction("移动", R.drawable.ic_arke_cut, onClick = onMove, modifier = Modifier.width(72.dp))
                    SelectionAction("复制到另栏", R.drawable.ic_arke_copy, onClick = onCopyOther, modifier = Modifier.width(88.dp))
                    SelectionAction("移到另栏", R.drawable.ic_arke_cut, onClick = onMoveOther, modifier = Modifier.width(88.dp))
                    SelectionAction("重命名", R.drawable.ic_arke_rename, onClick = onRename, modifier = Modifier.width(72.dp))
                    SelectionAction("删除", R.drawable.ic_arke_trash, danger = true, onClick = onDelete, modifier = Modifier.width(72.dp))
                    SelectionAction("分享", R.drawable.ic_arke_open_with, onClick = onShare, modifier = Modifier.width(72.dp))
                    SelectionAction("压缩", R.drawable.ic_arke_zip, onClick = onCompress, modifier = Modifier.width(72.dp))
                    SelectionAction("属性", R.drawable.ic_arke_info, enabled = singleSelected, onClick = onProperties, modifier = Modifier.width(72.dp))
                }
            } else {
                Row(modifier = base) {
                    SelectionAction("复制", R.drawable.ic_arke_copy, onClick = onCopy, modifier = Modifier.weight(1f))
                    SelectionAction("移动", R.drawable.ic_arke_cut, onClick = onMove, modifier = Modifier.weight(1f))
                    SelectionAction("重命名", R.drawable.ic_arke_rename, onClick = onRename, modifier = Modifier.weight(1f))
                    SelectionAction("删除", R.drawable.ic_arke_trash, danger = true, onClick = onDelete, modifier = Modifier.weight(1f))
                    SelectionAction("分享", R.drawable.ic_arke_open_with, onClick = onShare, modifier = Modifier.weight(1f))
                    SelectionAction("压缩", R.drawable.ic_arke_zip, onClick = onCompress, modifier = Modifier.weight(1f))
                    SelectionAction("属性", R.drawable.ic_arke_info, enabled = singleSelected, onClick = onProperties, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(
    label: String,
    icon: Int,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    val tint = when {
        !enabled -> c.disabled
        danger -> c.danger
        else -> c.ink
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
private fun ClipboardBar(
    clipboard: Clipboard,
    canPaste: Boolean,
    onPaste: () -> Unit,
    onClear: () -> Unit,
) {
    val c = Arke.colors
    Surface(color = c.overlay) {
        Column {
            ArkeHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_paste),
                    contentDescription = null,
                    tint = c.signal,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (clipboard.move) "待移动 ${clipboard.entries.size} 项" else "已复制 ${clipboard.entries.size} 项",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArkeTextButton(text = "粘贴到此", onClick = onPaste, enabled = canPaste)
                IconButton(onClick = onClear) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_close),
                        contentDescription = "清空剪贴板",
                        tint = c.muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initialName) }
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = confirmLabel,
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text) },
            )
        },
    ) {
        androidx.compose.material3.OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            label = { Text("名称") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BusyDialog(busy: BusyState, onCancel: () -> Unit) {
    val c = Arke.colors
    Dialog(onDismissRequest = {}) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.overlay,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(busy.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                if (busy.progress != null) {
                    LinearProgressIndicator(
                        progress = { busy.progress.coerceIn(0f, 1f) },
                        color = c.signal,
                        trackColor = c.wash,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(
                        color = c.signal,
                        trackColor = c.wash,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = busy.detail ?: "请稍候…",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArkeTextButton(text = "取消", onClick = onCancel)
            }
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    val c = Arke.colors
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arke_folder),
            contentDescription = null,
            tint = c.subtle,
            modifier = Modifier.size(44.dp),
        )
        Text("这个文件夹是空的", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            text = "点右下角按钮新建文件夹，或长按项目多选后粘贴、移到回收站。",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val c = Arke.colors
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arke_info),
            contentDescription = null,
            tint = c.danger,
            modifier = Modifier.size(36.dp),
        )
        Text("读取失败", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
        ArkePrimaryButton(text = "重试", onClick = onRetry)
    }
}

@Composable
private fun AboutDialog(nativeVersion: String, onDismiss: () -> Unit) {
    val c = Arke.colors
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "关于 Arke Android",
        buttons = {
            ArkePrimaryButton(text = "知道了", onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("版本 0.10.0（毛坯 · 任务中心 / 后台文件操作）", fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(
                text = nativeVersion,
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            Text(
                "0.10.0：复制 / 移动 / 删除 / 压缩 / 解压交给应用级任务中心与前台服务——切后台、锁屏也能继续，通知栏显示进度并可取消；同名冲突在任意页面弹出或从通知进入处理；任务面板汇总进行中与最近任务；应用被关闭时未完成的任务下次启动会提示。加入 GitHub Actions 与 Kotlin 单元测试。\n" +
                "0.9.1：根据 Android 9 真机测试修复 PDF 阅读器退出后内存不回退（显式回收页面位图、缩小缓存预算）、目录项重复 stat、回收站路径写死包名等问题。\n" +
                    "外观：对齐原版 Arke 的配色、字体与圆角规范——frame / paper / overlay 三层底色、强调色选中淡底、彩色文件类型图标、线框界面图标与琥珀色文件夹图标。设置页可选浅色 / 深色 / 跟随系统与 10 种强调色。\n" +
                    "标签页与双栏：顶部标签页条可新建/切换/关闭，每个标签页有自己的位置栈；双栏模式下手机上下分栏、宽屏左右分栏，两栏各自独立浏览/搜索/多选，选区栏可「复制到另栏 / 移到另栏」。\n" +
                    "书签与最近：可收藏当前文件夹、一键回到最近访问的目录；顶栏标题或栏标题的定位按钮可输入路径直接跳转。\n" +
                    "搜索增强：结果与当前目录筛选会高亮命中关键词；记录最近搜索关键词；结果显示所在位置路径。\n" +
                    "文件操作：多选、新建文件夹、重命名、批量重命名、移入自建回收站、复制/移动/粘贴、分享、属性；可「撤销」，同名冲突可保留两者/覆盖/跳过；属性页可看 SHA-256 与文件夹统计。\n" +
                    "压缩包：逐层浏览目录、点内部文件先取到缓存直接预览、一键解压到同名文件夹；多选后「压缩」可打成 zip。\n" +
                    "其他预览：RAW 内嵌 JPEG 与拍摄信息；SVG 预览；Markdown/文本、Office、EPUB、图片(含缩略图/EXIF)、PDF、音视频。\n" +
                    "PDF 阅读：设置里可选「轻阅版」或「Arke 原生」；轻阅版移植自 sslongxx/qingyue（MIT）。\n" +
                    "加密压缩包输入密码、网络位置、索引覆盖 SAF 目录、文本编辑还没开始。",
                style = MaterialTheme.typography.bodySmall,
                color = c.ink,
            )
            Text(
                "Arke 内核与图标素材采用 AGPL-3.0 许可（Koimsurai/Arke）。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }
}
