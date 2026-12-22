package com.arke.android.ui.browser

import android.app.Application
import android.text.format.Formatter
import androidx.lifecycle.viewModelScope
import com.arke.android.core.files.RenamePlan
import com.arke.android.core.files.ZipCreator
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.NodeIo
import com.arke.android.core.storage.RemoteNode
import com.arke.android.core.task.TaskFinished
import com.arke.android.core.task.TaskKind
import com.arke.android.core.task.TaskResult
import com.arke.android.core.task.TaskSpec
import com.arke.android.core.task.UndoOp
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ───────────── 文件操作 ─────────────

internal fun BrowserViewModel.createFolder(rawName: String) {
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

internal fun BrowserViewModel.rename(entry: Entry, rawName: String) {
    NodeIo.validateFileName(rawName)?.let { msg ->
        _state.update { it.copy(message = msg, canUndo = false) }
        return
    }
    launchBusy("正在重命名") {
        val after = repo.rename(entry, rawName)
        pane(activePaneId()).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
        if (after.name == entry.name) {
            "名称没有变化"
        } else {
            lastUndo = UndoOp.Rename(after, entry.name)
            "已重命名为「${after.name}」"
        }
    }
}

/** 批量重命名：按对话框生成的计划执行。 */
internal fun BrowserViewModel.batchRename(plan: RenamePlan) {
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
        pane(activePaneId()).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
        buildString {
            append("已重命名 ${outcome.renamed} 项")
            if (outcome.failed.isNotEmpty()) {
                append("，${outcome.failed.size} 项失败：${outcome.failed.first()}")
            }
        }
    }
}

internal fun BrowserViewModel.deleteSelected() {
    val entries = selectedEntries()
    if (entries.isEmpty()) return
    val paneId = activePaneId()
    // 网络位置没有回收站：删除是永久的，单独走永久删除任务（不可撤销）
    val (remoteEntries, localEntries) = entries.partition { it.node is RemoteNode }
    if (remoteEntries.isNotEmpty()) {
        submitTask(
            TaskSpec(
                kind = TaskKind.DELETE,
                title = "永久删除（${remoteEntries.size} 项）",
            ) { ctx ->
                var deleted = 0
                val failures = mutableListOf<String>()
                for ((index, entry) in remoteEntries.withIndex()) {
                    coroutineContext.ensureActive()
                    ctx.detail("${index + 1}/${remoteEntries.size}：${entry.name}")
                    try {
                        entry.node.delete()
                        deleted++
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        failures += "${entry.name}：${t.message ?: t.javaClass.simpleName}"
                    }
                }
                val message = when {
                    deleted == 0 -> "删除失败：${failures.firstOrNull() ?: "未知原因"}"
                    failures.isNotEmpty() ->
                        "已永久删除 $deleted 项，${failures.size} 项失败：${failures.first()}"
                    else -> "已永久删除 $deleted 项"
                }
                TaskResult(message = message, clearSelectionPaneId = paneId)
            },
        )
        if (localEntries.isEmpty()) return
    }
    val trashEntries = if (remoteEntries.isEmpty()) entries else localEntries
    submitTask(
        TaskSpec(
            kind = TaskKind.TRASH,
            title = "移到回收站（${trashEntries.size} 项）",
        ) { ctx ->
            val outcome = repo.moveToTrash(
                entries = trashEntries,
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

internal fun BrowserViewModel.copySelected() = markClipboard(move = false)

internal fun BrowserViewModel.moveSelected() = markClipboard(move = true)

/** 把选中的文件/文件夹压成 zip 放到当前（活动栏的）文件夹。 */
internal fun BrowserViewModel.compressSelected() {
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
internal fun BrowserViewModel.copySelectedToOtherPane() = transferSelectedToOther(move = false)

/** 双栏：把活动栏选中的项移动到另一栏当前文件夹。 */
internal fun BrowserViewModel.moveSelectedToOtherPane() = transferSelectedToOther(move = true)

internal fun BrowserViewModel.transferSelectedToOther(move: Boolean) {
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

internal fun BrowserViewModel.markClipboard(move: Boolean) {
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
    pane(activePaneId()).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
}

internal fun BrowserViewModel.clearClipboard() {
    _state.update { it.copy(clipboard = null) }
}

internal fun BrowserViewModel.paste() {
    val clip = _state.value.clipboard ?: return
    pasteInto(activePaneId(), clip)
}

/** 把剪贴板内容粘贴到指定栏的当前文件夹（另一栏也可以是目标）。 */
internal fun BrowserViewModel.pasteInto(paneId: Int, clip: Clipboard) {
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
internal fun BrowserViewModel.submitTask(spec: TaskSpec) {
    lastUndo = null
    _state.update { it.copy(message = null, canUndo = false) }
    taskManager.submit(spec)
}

/** 任务在主线程结束时收到：更新提示 / 撤销 / 剪贴板与选中状态，并刷新当前标签页。 */
internal fun BrowserViewModel.onTaskFinished(event: TaskFinished) {
    if (event.undo != null) lastUndo = event.undo
    if (event.clearClipboardId != null && _state.value.clipboard?.id == event.clearClipboardId) {
        _state.update { it.copy(clipboard = null) }
    }
    val clearPane = event.clearSelectionPaneId
    if (clearPane != null && panes.containsKey(clearPane)) {
        pane(clearPane).state.update { it.copy(selectedKeys = emptySet(), selectionAnchorKey = null) }
    }
    // 只有本次任务本身留下撤销凭据时才显示「撤销」，避免拿旧操作的撤销去配新消息
    _state.update { it.copy(message = event.message, canUndo = event.undo != null && lastUndo != null) }
    refreshActiveTab()
}

/** 撤销最近一次操作（删除/重命名/新建文件夹/粘贴/压缩）。 */
internal fun BrowserViewModel.undoLast() {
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

internal fun BrowserViewModel.cancelBusy() {
    busyJob?.cancel()
}

internal fun BrowserViewModel.consumeMessage() {
    lastUndo = null
    _state.update { it.copy(message = null, canUndo = false) }
}

internal fun BrowserViewModel.busyProgress(detail: String) {
    _state.update { s ->
        val busy = s.busy ?: return@update s
        s.copy(busy = busy.copy(detail = detail, progress = null))
    }
}

/** 跨卷复制/压缩时更新字节进度（有总大小时显示百分比，否则只显示已处理量）。 */
internal fun BrowserViewModel.busyBytes(done: Long, total: Long?) {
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
internal fun BrowserViewModel.launchBusy(title: String, block: suspend () -> String) {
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
