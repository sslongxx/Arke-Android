package com.arke.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.isPathUnder
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskStatus
import com.arke.android.ui.browser.BrowserScreen
import com.arke.android.ui.browser.BrowserViewModel
import com.arke.android.ui.browser.ConflictDialog
import com.arke.android.ui.browser.SystemUiEvent
import com.arke.android.ui.editor.EditorScreen
import com.arke.android.ui.preview.PreviewScreen
import com.arke.android.ui.settings.SettingsScreen
import com.arke.android.ui.tasks.TasksSheet
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeAccent
import com.arke.android.ui.theme.ArkeTheme
import com.arke.android.ui.theme.ThemeMode
import com.arke.android.ui.trash.TrashScreen

/**
 * 根界面：文件列表 ⇄ 预览页、回收站与设置页。
 * 主题模式与强调色在这里持有，改动后立即作用于整棵树并写入设置。
 * 任务中心的冲突询问与任务面板也挂在根部，任何页面都能处理。
 */
@Composable
fun ArkeApp(viewModel: BrowserViewModel = viewModel()) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val taskManager = remember { TaskManager.get(context) }
    val tasks by taskManager.tasks.collectAsState()
    val panelRequest by taskManager.panelRequests.collectAsState()
    var mode by remember {
        mutableStateOf(
            ThemeMode.entries.firstOrNull { it.name == settings.themeMode } ?: ThemeMode.SYSTEM,
        )
    }
    var accentId by remember { mutableStateOf(ArkeAccent.byId(settings.accent).id) }
    var previewEntry by remember { mutableStateOf<Entry?>(null) }
    var editorEntry by remember { mutableStateOf<Entry?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(false) }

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
                    val home = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "Arke").absolutePath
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

    ArkeTheme(mode = mode, accentId = accentId) {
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
                        mode = mode,
                        accentId = accentId,
                        onModeChange = { next ->
                            mode = next
                            settings.themeMode = next.name
                        },
                        onAccentChange = { id ->
                            accentId = id
                            settings.accent = id
                        },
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
                        onPreview = { previewEntry = it },
                        onOpenTrash = { showTrash = true },
                        onOpenSettings = { showSettings = true },
                        onOpenTasks = { showTasks = true },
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
    }
}
