package com.lx.manager.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lx.manager.core.prefs.AppSettings
import com.lx.manager.core.media.Wallpaper
import com.lx.manager.core.prefs.ToolbarAction
import com.lx.manager.core.prefs.WallpaperScrim
import com.lx.manager.core.remote.RemoteConnection
import com.lx.manager.core.storage.Entry
import com.lx.manager.core.storage.LocalNode
import com.lx.manager.core.storage.isPathUnder
import com.lx.manager.core.task.TaskManager
import com.lx.manager.core.task.TaskStatus
import com.lx.manager.ui.browser.AboutDialog
import com.lx.manager.ui.browser.BrowserScreen
import com.lx.manager.ui.browser.BrowserViewModel
import com.lx.manager.ui.browser.ConflictDialog
import com.lx.manager.ui.browser.RemoteEditDialog
import com.lx.manager.ui.browser.RemoteManagerDialog
import com.lx.manager.ui.browser.SystemUiEvent
import com.lx.manager.ui.browser.indexStatusLine
import com.lx.manager.ui.browser.rebuildIndex
import com.lx.manager.ui.browser.removeRemoteConnection
import com.lx.manager.ui.browser.saveRemoteConnection
import com.lx.manager.ui.editor.EditorScreen
import com.lx.manager.ui.preview.PreviewScreen
import com.lx.manager.ui.settings.SettingsScreen
import com.lx.manager.ui.settings.SettingsValues
import com.lx.manager.ui.tasks.TasksSheet
import com.lx.manager.ui.theme.Arke
import com.lx.manager.ui.theme.ArkeAccent
import com.lx.manager.ui.theme.ArkeTheme
import com.lx.manager.ui.theme.ThemeMode
import com.lx.manager.ui.trash.TrashScreen
import kotlinx.coroutines.launch

/**
 * 根界面：文件列表 ⇄ 预览页、回收站与设置页。
 * 主题模式、强调色、界面字号、列表密度与缩略图开关在这里持有，改动后立即作用于整棵树并写入设置。
 * 任务中心的冲突询问、任务面板、网络位置管理与更新说明也挂在根部，任何页面都能处理。
 */
@Composable
fun ArkeApp(viewModel: BrowserViewModel = viewModel()) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val taskManager = remember { TaskManager.get(context) }
    val ui by viewModel.state.collectAsState()
    val tasks by taskManager.tasks.collectAsState()
    val panelRequest by taskManager.panelRequests.collectAsState()
    var mode by remember {
        mutableStateOf(
            ThemeMode.entries.firstOrNull { it.name == settings.themeMode } ?: ThemeMode.SYSTEM,
        )
    }
    var accentId by remember { mutableStateOf(ArkeAccent.byId(settings.accent).id) }
    var uiScale by remember { mutableStateOf(settings.uiScale) }
    var listDensity by remember { mutableStateOf(settings.listDensity) }
    var showThumbnails by remember { mutableStateOf(settings.showThumbnails) }
    var toolbarActions by remember { mutableStateOf(settings.toolbarActions) }
    var tabletAutoDual by remember { mutableStateOf(settings.tabletAutoDual) }
    var wallpaperPath by remember { mutableStateOf(settings.wallpaperImage) }
    var wallpaperScrim by remember { mutableStateOf(settings.wallpaperScrim) }
    val wallpaperScope = rememberCoroutineScope()
    var defaultView by remember { mutableStateOf(viewModel.defaultViewMode()) }
    var pdfReader by remember { mutableStateOf(settings.pdfReader) }
    val isTablet = remember(context) {
        context.resources.configuration.smallestScreenWidthDp >= 600
    }
    var previewEntry by remember { mutableStateOf<Entry?>(null) }
    var editorEntry by remember { mutableStateOf<Entry?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showRemotes by remember { mutableStateOf(false) }
    var remoteEditorOpen by remember { mutableStateOf(false) }
    var remoteEditor by remember { mutableStateOf<RemoteConnection?>(null) }

    val treePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            showSettings = false
            viewModel.openTree(uri)
        }
    }

    // 背景图：系统文件选择器选图，复制到应用私有目录后保存路径；旧图一并清理。
    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            wallpaperScope.launch {
                val next = Wallpaper.import(context, uri)
                if (next == null) {
                    Toast.makeText(context, "无法读取所选图片", Toast.LENGTH_SHORT).show()
                } else {
                    val old = wallpaperPath
                    wallpaperPath = next
                    settings.wallpaperImage = next
                    Wallpaper.delete(context, old)
                }
            }
        }
    }

    LaunchedEffect(panelRequest) {
        if (panelRequest > 0) showTasks = true
    }

    // 外部分享 / 用 Arke 打开 / 桌面快捷方式：收起别的页面，切到浏览器或预览；
    // 存储卷被移除时，若正在预览该卷上的文件则关掉预览（浏览页由 ViewModel 退回上一位置并提示）。
    LaunchedEffect(viewModel) {
        viewModel.systemEvents.collect { event ->
            when (event) {
                is SystemUiEvent.ShowFolder -> {
                    showTrash = false
                    showSettings = false
                    showTasks = false
                    previewEntry = null
                    editorEntry = null
                }

                is SystemUiEvent.ShowPreview -> {
                    showTrash = false
                    showSettings = false
                    showTasks = false
                    editorEntry = null
                    previewEntry = event.entry
                }

                is SystemUiEvent.VolumeDetached -> {
                    val node = previewEntry?.node as? LocalNode
                    if (node != null && isPathUnder(node.file.absolutePath, event.rootPath)) {
                        previewEntry = null
                    }
                    val editing = editorEntry?.node as? LocalNode
                    if (editing != null && isPathUnder(editing.file.absolutePath, event.rootPath)) {
                        editorEntry = null
                    }
                }

                is SystemUiEvent.PermissionRevoked -> {
                    // 权限被收回后本机文件可能读不了：关掉本机文件的预览（SAF / 应用专属目录仍可读）
                    val node = previewEntry?.node as? LocalNode
                    val home = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "LX").absolutePath
                    if (node != null && !isPathUnder(node.file.absolutePath, home)) {
                        previewEntry = null
                    }
                    val editing = editorEntry?.node as? LocalNode
                    if (editing != null && !isPathUnder(editing.file.absolutePath, home)) {
                        editorEntry = null
                    }
                }
            }
        }
    }

    ArkeTheme(
        mode = mode,
        accentId = accentId,
        uiScale = uiScale,
        listDensity = listDensity,
        showThumbnails = showThumbnails,
        toolbarActions = toolbarActions,
    ) {
        val c = Arke.colors
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.ground),
        ) {
            val entry = previewEntry
            val editing = editorEntry
            when {
                editing != null -> {
                    EditorScreen(
                        entry = editing,
                        onClose = {
                            editorEntry = null
                            viewModel.refreshActiveTab()
                        },
                    )
                }

                entry != null -> {
                    BackHandler { previewEntry = null }
                    PreviewScreen(
                        entry = entry,
                        onClose = {
                            previewEntry = null
                            viewModel.refreshActiveTab()
                        },
                        onEdit = {
                            previewEntry = null
                            editorEntry = it
                        },
                    )
                }

                showSettings -> {
                    SettingsScreen(
                        values = SettingsValues(
                            mode = mode,
                            accentId = accentId,
                            uiScale = uiScale,
                            listDensity = listDensity,
                            defaultView = defaultView,
                            showHidden = ui.showHidden,
                            showThumbnails = showThumbnails,
                            tabletAutoDual = tabletAutoDual,
                            toolbarActions = toolbarActions,
                            isTablet = isTablet,
                            pdfReader = pdfReader,
                            indexScanning = ui.indexScanning,
                            indexStatus = indexStatusLine(ui),
                            remoteCount = ui.remoteConnections.size,
                            wallpaperPath = wallpaperPath,
                            wallpaperScrim = wallpaperScrim,
                        ),
                        onModeChange = { next ->
                            mode = next
                            settings.themeMode = next.name
                        },
                        onAccentChange = { id ->
                            accentId = id
                            settings.accent = id
                        },
                        onUiScaleChange = { next ->
                            uiScale = next
                            settings.uiScale = next
                        },
                        onListDensityChange = { next ->
                            listDensity = next
                            settings.listDensity = next
                        },
                        onPickWallpaper = { wallpaperPicker.launch("image/*") },
                        onRemoveWallpaper = {
                            val old = wallpaperPath
                            wallpaperPath = null
                            settings.wallpaperImage = null
                            Wallpaper.delete(context, old)
                        },
                        onWallpaperScrimChange = { next ->
                            wallpaperScrim = next
                            settings.wallpaperScrim = next
                        },
                        onDefaultViewChange = { next ->
                            defaultView = next
                            viewModel.setDefaultView(next)
                        },
                        onShowHiddenChange = { next -> viewModel.setShowHidden(next) },
                        onShowThumbnailsChange = { next ->
                            showThumbnails = next
                            settings.showThumbnails = next
                        },
                        onTabletAutoDualChange = { next ->
                            tabletAutoDual = next
                            settings.tabletAutoDual = next
                            if (isTablet) viewModel.setDualMode(next)
                        },
                        onToolbarActionsChange = { next: List<ToolbarAction> ->
                            val limited = next.take(ToolbarAction.MAX_VISIBLE)
                            toolbarActions = limited
                            settings.toolbarActions = limited
                        },
                        onPdfReaderChange = { next ->
                            pdfReader = next
                            settings.pdfReader = next
                        },
                        onRebuildIndex = { viewModel.rebuildIndex() },
                        onOpenTree = { treePicker.launch(null) },
                        onOpenRemotes = {
                            showSettings = false
                            showRemotes = true
                        },
                        onOpenAbout = { showAbout = true },
                        onClose = { showSettings = false },
                    )
                }

                showTrash -> {
                    TrashScreen(onClose = {
                        showTrash = false
                        viewModel.refreshActiveTab()
                    })
                }

                else -> {
                    BrowserScreen(
                        viewModel = viewModel,
                        wallpaperPath = wallpaperPath,
                        wallpaperScrim = wallpaperScrim,
                        onPreview = { previewEntry = it },
                        onOpenTrash = { showTrash = true },
                        onOpenSettings = { showSettings = true },
                        onOpenTasks = { showTasks = true },
                        onRequestRemote = { showRemotes = true },
                    )
                }
            }
        }

        // 同名冲突的询问在根上弹出：无论当前在哪个页面都能回答，任务本身在后台挂起等待。
        val conflictTask = tasks.firstOrNull { it.status == TaskStatus.WAITING_CONFLICT && it.conflict != null }
        LaunchedEffect(conflictTask?.id) {
            if (conflictTask != null) showTasks = false
        }
        if (conflictTask != null) {
            conflictTask.conflict?.let { prompt ->
                ConflictDialog(
                    prompt = prompt,
                    onAnswer = { decision, applyAll ->
                        taskManager.respondConflict(conflictTask.id, decision, applyAll)
                    },
                )
            }
        }

        if (showTasks) {
            TasksSheet(
                tasks = tasks,
                onCancel = { id -> taskManager.cancel(id) },
                onClearFinished = { taskManager.clearFinished() },
                onDismiss = { showTasks = false },
            )
        }

        if (showAbout) {
            AboutDialog(nativeVersion = ui.nativeVersion, onDismiss = { showAbout = false })
        }

        if (showRemotes) {
            RemoteManagerDialog(
                connections = ui.remoteConnections,
                onAdd = {
                    showRemotes = false
                    remoteEditor = null
                    remoteEditorOpen = true
                },
                onEdit = { connection ->
                    showRemotes = false
                    remoteEditor = connection
                    remoteEditorOpen = true
                },
                onDelete = { connection -> viewModel.removeRemoteConnection(connection) },
                onDismiss = { showRemotes = false },
            )
        }

        if (remoteEditorOpen) {
            RemoteEditDialog(
                initial = remoteEditor,
                onDismiss = {
                    remoteEditorOpen = false
                    showRemotes = true
                },
                onConfirm = { connection, password ->
                    viewModel.saveRemoteConnection(connection, password)
                    remoteEditorOpen = false
                    showRemotes = true
                },
            )
        }
    }
}
