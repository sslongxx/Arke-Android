package com.arke.android.ui.browser

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.produceState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.arke.android.core.AllFilesAccess
import com.arke.android.core.AppSettings
import com.arke.android.core.Entry
import com.arke.android.core.FileKind
import com.arke.android.core.PdfReaderChoice
import com.arke.android.core.LocalNode
import com.arke.android.core.SafNode
import com.arke.android.core.SortColumn
import com.arke.android.core.Thumbnails
import com.arke.android.core.ViewMode
import com.arke.android.core.fileKindOf
import com.arke.android.core.isImageFile
import com.arke.android.core.isVideoFile
import com.arke.android.core.StorageNode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private val PREVIEWABLE_EXTENSIONS = setOf("md", "markdown", "txt")

internal fun isTextPreviewable(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in PREVIEWABLE_EXTENSIONS

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onPreview: (Entry) -> Unit,
    onOpenTrash: () -> Unit,
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showAbout by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Entry?>(null) }
    var batchTargets by remember { mutableStateOf<BatchTargets?>(null) }
    var propertiesTarget by remember { mutableStateOf<Entry?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val selectedEntries = remember(state.entries, state.selectedKeys) {
        state.entries.filter { !it.requiresAllFilesAccess && it.node.key in state.selectedKeys }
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

    fun handleEntryClick(entry: Entry) {
        when {
            state.selectedKeys.isNotEmpty() -> viewModel.toggleSelection(entry)

            entry.isDirectory -> {
                if (entry.requiresAllFilesAccess && !state.permissionGranted) {
                    scope.launch {
                        snackbarHostState.showSnackbar("需要先授予「所有文件访问」权限")
                    }
                    requestAllFilesAccess()
                } else {
                    viewModel.enter(entry)
                }
            }

            fileKindOf(entry.name) != com.arke.android.core.FileKind.UNKNOWN -> onPreview(entry)

            else -> scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = "暂不支持预览 .${entry.name.substringAfterLast('.', "未知")}",
                    actionLabel = "用其他应用打开",
                    withDismissAction = true,
                )
                if (result == SnackbarResult.ActionPerformed) openWith(entry)
            }
        }
    }

    fun handleSearchHit(item: SearchResultItem) {
        val entry = item.entry
        if (entry.isDirectory) {
            viewModel.openSearchFolder(entry)
            return
        }
        if (fileKindOf(entry.name) != com.arke.android.core.FileKind.UNKNOWN) {
            onPreview(entry)
            return
        }
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "暂不支持预览 .${entry.name.substringAfterLast('.', "未知")}",
                actionLabel = "用其他应用打开",
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) openWith(entry)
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

    LaunchedEffect(state.message, state.canUndo) {
        val message = state.message
        if (message != null) {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (state.canUndo) "撤销" else null,
                duration = if (state.canUndo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && state.canUndo) viewModel.undoLast()
            viewModel.consumeMessage()
        }
    }

    BackHandler(enabled = state.searchOpen) { viewModel.closeSearch() }
    BackHandler(enabled = !state.searchOpen && state.selectedKeys.isNotEmpty()) { viewModel.clearSelection() }
    BackHandler(enabled = !state.searchOpen && state.selectedKeys.isEmpty() && state.canGoUp) { viewModel.goUp() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (state.searchOpen) {
                SearchTopBar(
                    query = state.query,
                    placeholder = if (state.searchGlobal) "全盘搜索（即输即搜）" else "搜索当前文件夹",
                    onQueryChange = viewModel::setQuery,
                    onClose = viewModel::closeSearch,
                )
            } else {
                TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    when {
                        state.selectedKeys.isNotEmpty() -> IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = "退出多选")
                        }

                        state.canGoUp -> IconButton(onClick = viewModel::goUp) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回上级")
                        }
                    }
                },
                title = {
                    if (state.selectedKeys.isNotEmpty()) {
                        Text(
                            text = "已选 ${selectedEntries.size} 项",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    } else {
                        Column {
                            Text(
                                text = state.placeName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.placePath,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (state.selectedKeys.isNotEmpty()) {
                        IconButton(onClick = viewModel::selectAll) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "全选")
                        }
                    } else {
                        IconButton(onClick = viewModel::openSearch) {
                            Icon(Icons.Filled.Search, contentDescription = "搜索")
                        }
                        if (!state.isVolumesPlace) {
                            IconButton(onClick = viewModel::goHome) {
                                Icon(Icons.Filled.Home, contentDescription = "存储位置")
                            }
                        }
                        if (!state.isVolumesPlace) {
                            IconButton(onClick = viewModel::toggleViewMode) {
                                Icon(
                                    imageVector = if (state.viewMode == ViewMode.LIST) {
                                        Icons.Filled.GridView
                                    } else {
                                        Icons.AutoMirrored.Filled.ViewList
                                    },
                                    contentDescription = if (state.viewMode == ViewMode.LIST) "切换到网格视图" else "切换到列表视图",
                                )
                            }
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (!state.isVolumesPlace) {
                                    DropdownMenuItem(
                                        text = { Text("新建文件夹") },
                                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            showNewFolder = true
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("打开授权文件夹…") },
                                    leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        treePicker.launch(null)
                                    },
                                )
                                HorizontalDivider()
                                if (!state.isVolumesPlace) {
                                    Text(
                                        text = "视图",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    )
                                    ViewMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(mode.label) },
                                            onClick = { viewModel.setViewMode(mode) },
                                            trailingIcon = {
                                                if (state.viewMode == mode) {
                                                    Icon(Icons.Filled.Check, contentDescription = null)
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
                                        if (state.showHidden) Icon(Icons.Filled.Check, contentDescription = null)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("重建全盘索引") },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.rebuildIndex()
                                    },
                                    trailingIcon = {
                                        if (state.indexCount > 0) {
                                            Text(
                                                text = "${state.indexCount} 项",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                )
                                HorizontalDivider()
                                Text(
                                    text = if (state.sortOrder.mixed) "排序（文件夹与文件一起）" else "排序（文件夹在前）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                                SortColumn.entries.forEach { column ->
                                    val active = state.sortOrder.column == column
                                    DropdownMenuItem(
                                        text = { Text(column.label) },
                                        onClick = { viewModel.setSortColumn(column) },
                                        trailingIcon = {
                                            if (active) {
                                                Text(
                                                    text = if (state.sortOrder.ascending) "↑" else "↓",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("文件夹与文件一起排序") },
                                    onClick = { viewModel.toggleMixedSort() },
                                    trailingIcon = {
                                        if (state.sortOrder.mixed) Icon(Icons.Filled.Check, contentDescription = null)
                                    },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("回收站") },
                                    leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        onOpenTrash()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("设置") },
                                    leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        showSettings = true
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
                state.selectedKeys.isNotEmpty() -> SelectionBar(
                    singleSelected = selectedEntries.size == 1,
                    onCopy = viewModel::copySelected,
                    onMove = viewModel::moveSelected,
                    onRename = {
                        val selected = selectedEntries
                        if (selected.size == 1) {
                            renameTarget = selected.first()
                        } else if (selected.size > 1) {
                            val keys = state.selectedKeys
                            batchTargets = BatchTargets(
                                entries = selected,
                                reservedNames = state.entries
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

                !state.searchOpen && state.clipboard != null -> ClipboardBar(
                    clipboard = state.clipboard!!,
                    canPaste = !state.isVolumesPlace,
                    onPaste = viewModel::paste,
                    onClear = viewModel::clearClipboard,
                )
            }
        },
        floatingActionButton = {
            if (!state.isVolumesPlace && !state.searchOpen && state.selectedKeys.isEmpty() && state.clipboard == null) {
                FloatingActionButton(
                    onClick = { showNewFolder = true },
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "新建文件夹")
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))

                state.error != null -> ErrorState(
                    message = state.error.orEmpty(),
                    onRetry = viewModel::refresh,
                    modifier = Modifier.align(Alignment.Center),
                )

                state.searchOpen -> SearchPane(
                    state = state,
                    viewModel = viewModel,
                    onEntryClick = ::handleEntryClick,
                    onSearchHitClick = ::handleSearchHit,
                    modifier = Modifier.fillMaxSize(),
                )

                state.entries.isEmpty() -> EmptyState(Modifier.align(Alignment.Center))

                else -> Column(modifier = Modifier.fillMaxSize()) {
                    if (state.isVolumesPlace && !state.permissionGranted) {
                        PermissionCard(onGrant = ::requestAllFilesAccess)
                    }
                    if (state.isVolumesPlace) {
                        GlobalSearchCard(state = state, onClick = viewModel::openSearch)
                    }
                    val effectiveView = if (state.isVolumesPlace) ViewMode.LIST else state.viewMode
                    val onEntryLongClick: (Entry) -> Unit = { entry ->
                        if (!entry.requiresAllFilesAccess && !state.isVolumesPlace) {
                            viewModel.toggleSelection(entry)
                        }
                    }
                    when (effectiveView) {
                        ViewMode.LIST -> EntryList(
                            entries = state.entries,
                            selectedKeys = state.selectedKeys,
                            modifier = Modifier.weight(1f),
                            onClick = ::handleEntryClick,
                            onLongClick = onEntryLongClick,
                        )

                        ViewMode.GRID -> EntryGrid(
                            entries = state.entries,
                            selectedKeys = state.selectedKeys,
                            modifier = Modifier.weight(1f),
                            onClick = ::handleEntryClick,
                            onLongClick = onEntryLongClick,
                        )

                        ViewMode.PHOTO -> PhotoGrid(
                            entries = state.entries,
                            selectedKeys = state.selectedKeys,
                            modifier = Modifier.weight(1f),
                            onClick = ::handleEntryClick,
                            onLongClick = onEntryLongClick,
                        )
                    }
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
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("移到回收站？") },
            text = {
                Text("将把选中的 ${selectedEntries.size} 项移到回收站。删除后可在提示条点「撤销」立即还原，也可在右上角菜单的「回收站」里找回。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteSelected()
                }) { Text("移到回收站", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }

    state.conflict?.let { prompt ->
        ConflictDialog(prompt = prompt, onAnswer = viewModel::answerConflict)
    }

    if (state.conflict == null) {
        state.busy?.let { busy ->
            BusyDialog(busy = busy, onCancel = viewModel::cancelBusy)
        }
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
        AboutDialog(nativeVersion = state.nativeVersion, onDismiss = { showAbout = false })
    }

    if (showSettings) {
        SettingsDialog(onDismiss = { showSettings = false })
    }
}

@Composable
private fun SettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    var reader by remember { mutableStateOf(settings.pdfReader) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "PDF 阅读器",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PdfReaderChoice.entries.forEach { choice ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                reader = choice
                                settings.pdfReader = choice
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = reader == choice,
                            onClick = {
                                reader = choice
                                settings.pdfReader = choice
                            },
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = 6.dp)) {
                            Text(text = choice.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = choice.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    text = "选择后，下次打开 PDF 时生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

@Composable
private fun PermissionCard(onGrant: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text("需要「所有文件访问」权限", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "授权后才能浏览、修改内部存储和 SD 卡里的文件；应用专属目录不需要这个权限。\n" +
                    "点「去授权」打开系统设置页，打开开关后返回本页自动生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onGrant) { Text("去授权") }
        }
    }
}

/** 索引状态的简短描述，首页卡片与全盘搜索页共用。 */
private fun indexStatusLine(state: BrowserUiState): String = when {
    state.indexScanning && state.indexReady -> "已索引 ${state.indexCount} 项 · 正在更新…"
    state.indexScanning -> "正在建立索引 · 已扫描 ${state.indexScanned} 项"
    state.indexReady -> "已索引 ${state.indexCount} 项"
    else -> "索引准备中…"
}

@Composable
private fun GlobalSearchCard(state: BrowserUiState, onClick: () -> Unit) {
    val roots = state.indexRootsLabel.ifEmpty { "本机存储" }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("全盘搜索", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "在${roots}里即输即搜 · ${indexStatusLine(state)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EntryList(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        itemsIndexed(entries, key = { index, entry -> "${entry.name}#$index" }) { _, entry ->
            EntryRow(
                entry = entry,
                selected = entry.node.key in selectedKeys,
                onClick = { onClick(entry) },
                onLongClick = { onLongClick(entry) },
            )
            HorizontalDivider(
                modifier = Modifier.padding(start = 74.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: Entry,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(40.dp),
        ) {
            if (canThumbnail(entry, folders = false)) {
                EntryThumb(entry, modifier = Modifier.fillMaxSize())
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = entryIcon(entry),
                        contentDescription = null,
                        tint = if (entry.isDirectory) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            (entry.subtitle ?: entrySubtitle(entry))?.let { subtitle ->
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 该条目能否生成缩略图：图片、视频、PDF，以及网格里的文件夹（内部图片拼图）。 */
private fun canThumbnail(entry: Entry, folders: Boolean): Boolean = when {
    entry.isDirectory -> folders
    isImageFile(entry.name) || isVideoFile(entry.name) -> true
    fileKindOf(entry.name) == FileKind.PDF -> true
    else -> false
}

@Composable
private fun EntryGrid(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItemsIndexed(entries, key = { index, entry -> "${entry.node.key}#$index" }) { _, entry ->
            GridTile(
                entry = entry,
                selected = entry.node.key in selectedKeys,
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
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = remember(entries) { photoSections(entries) }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalItemSpacing = 8.dp,
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            item(
                key = "header:$sectionIndex:${section.title}",
                span = StaggeredGridItemSpan.FullLine,
            ) {
                Text(
                    text = "${section.title} · ${section.entries.size} 项",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp),
                )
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
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    tileAspect: Float? = null,
    fit: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(tileAspect ?: 1f)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            EntryThumb(
                entry = entry,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                folders = true,
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "已选中",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = entry.name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
            maxLines = if (tileAspect != null) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun EntryThumb(
    entry: Entry,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    folders: Boolean = false,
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
            Icon(
                imageVector = entryIcon(entry),
                contentDescription = null,
                tint = if (entry.isDirectory) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(if (entry.isDirectory) 34.dp else 24.dp),
            )
        }
    }
}

private fun entryIcon(entry: Entry): ImageVector = when {
    entry.isDirectory && entry.requiresAllFilesAccess -> Icons.Filled.Storage
    entry.isDirectory -> Icons.Filled.Folder
    isTextPreviewable(entry.name) -> Icons.Filled.Description
    else -> Icons.AutoMirrored.Filled.InsertDriveFile
}

@Composable
private fun entrySubtitle(entry: Entry): String? {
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
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            SelectionAction("复制", Icons.Filled.ContentCopy, onClick = onCopy)
            SelectionAction("移动", Icons.AutoMirrored.Filled.DriveFileMove, onClick = onMove)
            SelectionAction("重命名", Icons.Filled.Edit, onClick = onRename)
            SelectionAction("删除", Icons.Filled.Delete, onClick = onDelete)
            SelectionAction("分享", Icons.Filled.Share, onClick = onShare)
            SelectionAction("压缩", Icons.Filled.FolderZip, onClick = onCompress)
            SelectionAction("属性", Icons.Filled.Info, enabled = singleSelected, onClick = onProperties)
        }
    }
}

@Composable
private fun RowScope.SelectionAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun ClipboardBar(
    clipboard: Clipboard,
    canPaste: Boolean,
    onPaste: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (clipboard.move) "待移动 ${clipboard.entries.size} 项" else "已复制 ${clipboard.entries.size} 项",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onPaste, enabled = canPaste) { Text("粘贴到此") }
            IconButton(onClick = onClear) {
                Icon(Icons.Filled.Close, contentDescription = "清空剪贴板")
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("名称") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun BusyDialog(busy: BusyState, onCancel: () -> Unit) {
    Dialog(onDismissRequest = {}) {
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp)
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(busy.title, style = MaterialTheme.typography.titleMedium)
                if (busy.progress != null) {
                    LinearProgressIndicator(
                        progress = { busy.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = busy.detail ?: "请稍候…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = onCancel) { Text("取消") }
            }
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.FolderOpen,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(56.dp),
        )
        Text("这个文件夹是空的", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "点右下角按钮新建文件夹，或长按项目多选后粘贴、移到回收站。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("读取失败", style = MaterialTheme.typography.titleMedium)
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onRetry) { Text("重试") }
    }
}

@Composable
private fun AboutDialog(nativeVersion: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("关于 Arke Android") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("版本 0.7.0（毛坯）", fontWeight = FontWeight.Medium)
                Text(
                    text = nativeVersion,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "文件操作：多选、新建文件夹、重命名、批量重命名（加序号/查找替换）、移入自建回收站、复制/移动/粘贴、分享、属性。\n" +
                        "操作可靠性：同卷删除/还原/移动直接改名秒完成（跨卷或 SAF 回退复制，并显示字节进度/百分比）；删除、重命名、新建文件夹、粘贴后可在提示条点「撤销」；同名冲突可逐项或全部选择保留两者/覆盖/跳过；属性页可看 SHA-256 与文件夹统计。\n" +
                        "压缩包：独立页面逐层浏览目录（不再整包读入内存）、点内部文件先取到缓存直接预览、一键解压到同名文件夹（带进度可取消）；多选后底部「压缩」可打成 zip。\n" +
                        "其他预览：相机 RAW（CR2/NEF/ARW/DNG/RAF/CR3 等）读取内嵌 JPEG 预览与拍摄信息；SVG 用关闭脚本的 WebView 渲染。\n" +
                        "预览：Markdown/文本、Office(docx/xlsx/pptx)、EPUB 封面、压缩包目录、图片(含缩略图/EXIF)、PDF、音视频。\n" +
                        "排序/筛选/递归搜索：用 arke-core 的 SortSpec、Query 语法与 filter_by_query（自然排序、类型排序、拼音/模糊匹配、ext:/size:/dm:/type: 筛选）。\n" +
                        "全盘索引：用 arke-core IndexService 遍历内部存储 / SD 卡，索引缓存在应用目录，搜索页切到「全盘搜索」即输即搜（按名称与筛选条件，不读文件内容）。\n" +
                        "视图：列表 / 网格 / 照片（按月分组的原比例瀑布流）；每个文件夹记住自己的视图与排序，未设过的文件夹沿上级继承。\n" +
                        "缩略图：图片（含 EXIF 方向）、视频首帧、PDF 首页、文件夹内图片拼图。\n" +
                        "PDF 阅读：可在设置里选「轻阅版」（连续滚动、双指缩放、页面总览、跳页、书签、三档夜间模式）或「Arke 原生」（逐页翻页）；轻阅版移植自 sslongxx/qingyue（MIT）。\n" +
                        "预览走 arke-formats；递归搜索用 arke-core SearchService（原生路径）或 Kotlin 遍历 + 内核匹配（SAF）。\n" +
                        "加密压缩包输入密码、网络位置、索引覆盖 SAF 目录还没开始。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Arke 内核采用 AGPL-3.0 许可。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
    )
}


// ───────────────────────── 搜索 / 筛选界面 ─────────────────────────

private val TYPE_CHIPS = listOf(
    "图片" to "type:image",
    "文档" to "type:document",
    "视频" to "type:video",
    "音频" to "type:audio",
    "代码" to "type:code",
    "压缩包" to "type:archive",
    "文件夹" to "type:folder",
)

private fun queryTokens(query: String): List<String> =
    query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

private fun hasQueryToken(query: String, token: String): Boolean =
    queryTokens(query).any { it.equals(token, ignoreCase = true) }

private fun hasContentTerm(query: String): Boolean =
    queryTokens(query).any { it.startsWith("content:", ignoreCase = true) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出搜索")
            }
        },
        title = {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyLarge) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        },
        actions = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = "清空搜索词")
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchChipRow(
    query: String,
    global: Boolean,
    recursive: Boolean,
    onGlobalChange: (Boolean) -> Unit,
    onRecursiveChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
) {
    val tokens = remember(query) { queryTokens(query) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = global,
            onClick = { onGlobalChange(!global) },
            label = { Text("全盘搜索") },
        )
        FilterChip(
            selected = recursive && !global,
            onClick = { onRecursiveChange(!recursive) },
            enabled = !global,
            label = { Text("包含子文件夹") },
        )
        TYPE_CHIPS.forEach { (label, token) ->
            val active = hasQueryToken(query, token)
            FilterChip(
                selected = active,
                onClick = {
                    val next = if (active) {
                        tokens.filterNot { it.equals(token, ignoreCase = true) }
                    } else {
                        tokens + token
                    }
                    onQueryChange(next.joinToString(" "))
                },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun SearchPane(
    state: BrowserUiState,
    viewModel: BrowserViewModel,
    onEntryClick: (Entry) -> Unit,
    onSearchHitClick: (SearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SearchChipRow(
            query = state.query,
            global = state.searchGlobal,
            recursive = state.recursive,
            onGlobalChange = viewModel::setGlobal,
            onRecursiveChange = viewModel::setRecursive,
            onQueryChange = viewModel::setQuery,
        )
        if (state.searchGlobal) {
            GlobalSearchResults(
                state = state,
                onRebuild = viewModel::rebuildIndex,
                onSearchHitClick = onSearchHitClick,
                modifier = Modifier.weight(1f),
            )
        } else if (state.recursive) {
            RecursiveResults(
                state = state,
                onSearchHitClick = onSearchHitClick,
                modifier = Modifier.weight(1f),
            )
        } else {
            CurrentFolderFilter(
                state = state,
                viewModel = viewModel,
                onEntryClick = onEntryClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun GlobalSearchResults(
    state: BrowserUiState,
    onRebuild: () -> Unit,
    onSearchHitClick: (SearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append(indexStatusLine(state))
                        if (state.indexRootsLabel.isNotEmpty()) append(" · 覆盖 ${state.indexRootsLabel}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.query.isNotBlank() && !hasContentTerm(state.query)) {
                    Text(
                        text = if (state.searchRunning) {
                            "正在查找…"
                        } else {
                            "命中 ${state.searchMatched} 项"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onRebuild) { Text("重建索引") }
        }
        if (state.query.isNotBlank()) {
            if (hasContentTerm(state.query)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "全盘索引只匹配文件名和条件，不读文件内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "要按内容找，请关掉「全盘搜索」并打开「包含子文件夹」，在当前文件夹里搜。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            } else if (state.searchTruncated || state.searchMatched > state.searchHits.size) {
                Text(
                    text = "只列出前 ${state.searchHits.size} 项，关键词再具体一些可以缩小范围",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }
        }

        val contentTerm = state.query.isNotBlank() && hasContentTerm(state.query)
        when {
            state.query.isBlank() -> GlobalSearchHint(
                state = state,
                modifier = Modifier.fillMaxSize(),
            )

            contentTerm -> Box(Modifier.fillMaxSize())

            state.searchHits.isNotEmpty() -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(
                    state.searchHits,
                    key = { index, item -> "${item.entry.node.key}#$index" },
                ) { _, item ->
                    SearchHitRow(item = item, onClick = { onSearchHitClick(item) })
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 74.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }

            state.searchRunning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )
            }

            else -> FilterEmptyState(
                hint = "换个文件名关键词试试；全盘索引只匹配名称和筛选条件，不搜文件内容。",
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun GlobalSearchHint(state: BrowserUiState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text("全盘即输即搜", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "在${state.indexRootsLabel.ifEmpty { "本机存储" }}里按文件名搜索，输入即出结果；支持拼音首字母、模糊匹配和条件筛选：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "ext:pdf   type:image   size:>10mb\ndm:today   file:   folder:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "索引保存在应用目录里，下次打开直接可用；文件有变化时可点右上角「重建索引」。content: 内容搜索请在「包含子文件夹」里用。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CurrentFolderFilter(
    state: BrowserUiState,
    viewModel: BrowserViewModel,
    onEntryClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Text(
                text = buildString {
                    append("筛选结果 ${state.visibleEntries.size} / ${state.entries.size} 项")
                    if (state.query.isBlank()) append(" · 输入名称或 ext:pdf 等条件")
                    if (state.similarCount > 0) append(" · 其中 ${state.similarCount} 项为近似匹配")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasContentTerm(state.query)) {
                Text(
                    text = "content: 内容搜索需要打开「包含子文件夹」",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        if (state.visibleEntries.isEmpty() && state.query.isNotBlank()) {
            FilterEmptyState(modifier = Modifier.weight(1f))
        } else {
            EntryList(
                entries = state.visibleEntries,
                selectedKeys = state.selectedKeys,
                modifier = Modifier.weight(1f),
                onClick = onEntryClick,
                onLongClick = { entry ->
                    if (!entry.requiresAllFilesAccess) viewModel.toggleSelection(entry)
                },
            )
        }
    }
}

@Composable
private fun RecursiveResults(
    state: BrowserUiState,
    onSearchHitClick: (SearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.query.isBlank()) {
        SearchHint(modifier = modifier)
        return
    }
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Text(
                text = buildString {
                    append(if (state.searchRunning) "正在搜索 · " else "搜索完成 · ")
                    append("已扫描 ${state.searchScanned} 项 · 命中 ${state.searchMatched} 项")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.searchFromSaf) {
                Text(
                    text = "SAF 目录：按名称和筛选条件搜索，不支持 content: 内容搜索",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.searchErrors > 0) {
                Text(
                    text = "有 ${state.searchErrors} 个目录读取失败，已跳过",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.searchTruncated || state.searchMatched > state.searchHits.size) {
                Text(
                    text = "只列出前 ${state.searchHits.size} 项，关键词再具体一些可以缩小范围",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            state.searchHits.isNotEmpty() -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(
                    state.searchHits,
                    key = { index, item -> "${item.entry.node.key}#$index" },
                ) { _, item ->
                    SearchHitRow(item = item, onClick = { onSearchHitClick(item) })
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 74.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }

            state.searchRunning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )
            }

            else -> FilterEmptyState(modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SearchHint(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text("搜索当前文件夹及子文件夹", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "直接输入名称即可，支持拼音首字母和多个词；也可以加条件：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "ext:pdf   type:image   size:>10mb\ndm:today   file:   folder:   content:关键词",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "content: 会读取本地文件内容，SAF 目录不支持；关掉「包含子文件夹」则只在当前目录筛选。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchHitRow(item: SearchResultItem, onClick: () -> Unit) {
    val entry = item.entry
    val location = if (item.relativePath.isNotEmpty() && item.relativePath != entry.name) {
        item.relativePath
    } else {
        entrySubtitle(entry).orEmpty()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(40.dp),
        ) {
            if (canThumbnail(entry, folders = false)) {
                EntryThumb(entry, modifier = Modifier.fillMaxSize())
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = entryIcon(entry),
                        contentDescription = null,
                        tint = if (entry.isDirectory) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (location.isNotEmpty()) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            if (!item.snippet.isNullOrBlank()) {
                Text(
                    text = item.snippet.orEmpty().trim(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FilterEmptyState(
    modifier: Modifier = Modifier,
    hint: String = "换个关键词，或者打开「包含子文件夹」搜索更深一层。",
) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text("没有匹配的项", style = MaterialTheme.typography.titleMedium)
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
