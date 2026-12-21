package com.arke.android.ui.browser

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.viewModelScope
import com.arke.android.core.files.FileKind
import com.arke.android.core.files.FileNames
import com.arke.android.core.files.fileKindOf
import com.arke.android.core.intent.FolderShortcut
import com.arke.android.core.intent.ReceiveStore
import com.arke.android.core.intent.SystemRequest
import com.arke.android.core.storage.AllFilesAccess
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.SafNode
import com.arke.android.core.task.TaskOperations
import java.io.File
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ───────────── 系统入口（分享接收 / 用 Arke 打开 / 固定到桌面） ─────────────

/** 处理从外部应用或桌面快捷方式进入 Arke 的请求。 */
internal fun BrowserViewModel.handleSystemRequest(request: SystemRequest) {
    when (request) {
        is SystemRequest.OpenFolder -> viewModelScope.launch { openFolderPath(request.path) }
        is SystemRequest.OpenUri -> viewModelScope.launch { openExternalUri(request.uri) }
        is SystemRequest.Receive -> receiveShared(request.uris, request.text)
    }
}

/** 把当前文件夹固定为桌面快捷方式（仅本机文件夹，授权文件夹暂不支持）。 */
internal fun BrowserViewModel.pinCurrentFolderToDesktop() {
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

internal fun BrowserViewModel.postMessage(text: String) {
    _state.update { it.copy(message = text, canUndo = false) }
}

internal suspend fun BrowserViewModel.openFolderPath(path: String) {
    val error = jumpToPath(activePaneId(), path)
    if (error == null) {
        _systemEvents.trySend(SystemUiEvent.ShowFolder(path))
    } else {
        postMessage(error)
    }
}

internal fun BrowserViewModel.receiveShared(uris: List<Uri>, text: String?) {
    val app = getApplication<Application>()
    val target = ReceiveStore.resolve(app)
    val what = if (uris.isEmpty()) "文本" else "${uris.size} 个文件"
    taskManager.submit(TaskOperations.receive(app, target, uris, text))
    postMessage("正在接收${what}到「${target.label}」，进度见通知或「任务」")
}

internal suspend fun BrowserViewModel.openExternalUri(uri: Uri) {
    val app = getApplication<Application>()
    when (uri.scheme?.lowercase()) {
        "file" -> openLocalFile(uri.path)
        "content" -> openContentUri(app, uri)
        else -> postMessage("不支持的文件地址：$uri")
    }
}

/** `file://` 路径：目录直接跳转；能预览的文件直接预览；其他类型定位到所在文件夹。 */
internal suspend fun BrowserViewModel.openLocalFile(path: String?) {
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
internal suspend fun BrowserViewModel.openContentUri(app: Application, uri: Uri) {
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
