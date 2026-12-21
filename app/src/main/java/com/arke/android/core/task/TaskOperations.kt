package com.arke.android.core.task

import android.content.Context
import android.net.Uri
import com.arke.android.core.files.FileNames
import com.arke.android.core.intent.ReceiveStore
import com.arke.android.core.intent.ReceiveTarget
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.NodeIo
import com.arke.android.core.storage.StorageNode
import com.arke.android.nativebridge.ArkeNative
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 由界面直接提交给 [TaskManager] 的任务构造器（与界面状态无关的操作）。 */
object TaskOperations {
    /**
     * 解压一个本机压缩包到它旁边的同名文件夹。原生解压只有一个后台实例，
     * 串行队列保证同一时间只跑一个解压任务；取消时通知原生线程并等它收尾。
     */
    fun extract(
        entry: Entry,
        destParent: StorageNode? = null,
        password: String? = null,
    ): TaskSpec = TaskSpec(
        kind = TaskKind.EXTRACT,
        title = "解压「${entry.name}」",
    ) { ctx -> runExtract(entry, destParent, password, ctx) }

    private suspend fun runExtract(
        entry: Entry,
        destParent: StorageNode?,
        password: String?,
        ctx: TaskScope,
    ): TaskResult {
        val localFile = (entry.node as? LocalNode)?.file
            ?: throw IOException("只能解压本机文件")
        val parent = destParent ?: entry.node.parent() ?: throw IOException("找不到压缩包所在文件夹")
        val folderName = NodeIo.uniqueName(parent, FileNames.archiveFolderName(entry.name))
        val destNode = parent.createDirectory(folderName)
        val destFile = (destNode as? LocalNode)?.file
        if (destFile == null) {
            runCatching { destNode.delete() }
            throw IOException("只能解压到本机文件夹")
        }
        val start = ArkeNative.archiveExtractStart(localFile.absolutePath, destFile.absolutePath, password)
        if (!start.ok) {
            runCatching { destNode.delete() }
            throw IOException(start.error ?: "无法开始解压")
        }
        var lastFiles = 0
        try {
            while (true) {
                delay(180)
                val status = ArkeNative.archiveExtractStatus() ?: throw IOException("解压状态丢失")
                lastFiles = status.files
                if (status.finished) {
                    if (status.error != null) throw IOException(status.error)
                    if (status.cancelled) {
                        throw TaskCancelledException(
                            "已取消解压（已解压的 ${status.files} 个文件保留在「$folderName」）",
                        )
                    }
                    ctx.detail("已解压 ${status.files} 个文件")
                    val message = buildString {
                        append("已解压 ${status.files} 个文件到「$folderName」")
                        if (status.skippedExisting > 0) append("，跳过已存在 ${status.skippedExisting} 项")
                        if (status.skippedUnsafe > 0) append("，跳过不安全/不支持 ${status.skippedUnsafe} 项")
                    }
                    return TaskResult(message = message)
                }
                ctx.bytes(status.done, if (status.total > 0) status.total else null)
            }
        } catch (c: TaskCancelledException) {
            throw c
        } catch (c: CancellationException) {
            // 用户取消或服务超时：让原生线程停下并等它收尾，再报告已保留的文件数
            withContext(NonCancellable) {
                runCatching { ArkeNative.archiveExtractCancel() }
                var waited = 0
                while (waited < 5000) {
                    delay(100)
                    waited += 100
                    val status = runCatching { ArkeNative.archiveExtractStatus() }.getOrNull() ?: break
                    lastFiles = status.files
                    if (status.finished || !status.started) break
                }
            }
            throw TaskCancelledException("已取消解压（已解压的 $lastFiles 个文件保留在「$folderName」）")
        }
    }

    /**
     * 接收外部分享进来的文件 / 纯文本，保存到 [target] 目录（重名自动加序号）。
     * 在任务中心里运行：有进度、可取消；取消时没写完的半成品删掉，已完成的保留。
     */
    fun receive(
        context: Context,
        target: ReceiveTarget,
        uris: List<Uri>,
        text: String?,
    ): TaskSpec {
        val total = uris.size + if (text != null) 1 else 0
        val title = when {
            uris.isEmpty() && text != null -> "接收文本到「${target.label}」"
            total == 1 -> "接收文件到「${target.label}」"
            else -> "接收 $total 项到「${target.label}」"
        }
        return TaskSpec(kind = TaskKind.RECEIVE, title = title) { ctx ->
            runReceive(context.applicationContext, target, uris, text, total, ctx)
        }
    }

    private suspend fun runReceive(
        context: Context,
        target: ReceiveTarget,
        uris: List<Uri>,
        text: String?,
        total: Int,
        ctx: TaskScope,
    ): TaskResult {
        if (!target.dir.isDirectory && !target.dir.mkdirs()) {
            throw IOException("无法创建接收文件夹：${target.dir.absolutePath}")
        }
        val folder = LocalNode(target.dir)
        val metas = uris.map { ReceiveStore.query(context, it) }
        val knownSizes = metas.map { it.size }
        val totalBytes = if (knownSizes.isNotEmpty() && knownSizes.all { it != null }) {
            knownSizes.sumOf { it ?: 0L }
        } else {
            null
        }
        var doneBytes = 0L
        var saved = 0
        val failures = mutableListOf<String>()

        try {
            uris.forEachIndexed { i, uri ->
                val meta = metas[i]
                val label = meta.name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "文件"
                val wanted = FileNames.safeReceiveName(meta.name, "接收文件-${i + 1}")
                val name = NodeIo.uniqueName(folder, wanted)
                val dest = File(target.dir, name)
                ctx.detail("正在保存 ${i + 1}/$total：$name")
                try {
                    val input = openUriInput(context, uri) ?: throw IOException("无法读取来源")
                    input.use { src ->
                        dest.outputStream().use { dst ->
                            val buffer = ByteArray(64 * 1024)
                            var lastReport = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = src.read(buffer)
                                if (read < 0) break
                                dst.write(buffer, 0, read)
                                doneBytes += read
                                val now = System.currentTimeMillis()
                                if (now - lastReport >= 200L) {
                                    lastReport = now
                                    ctx.bytes(doneBytes, totalBytes)
                                }
                            }
                        }
                    }
                    saved++
                    ctx.bytes(doneBytes, totalBytes)
                } catch (c: CancellationException) {
                    runCatching { dest.delete() }
                    throw c
                } catch (t: Throwable) {
                    runCatching { dest.delete() }
                    failures += "$label：${t.message ?: t.javaClass.simpleName}"
                }
            }

            if (text != null) {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val name = NodeIo.uniqueName(folder, FileNames.sharedTextFileName(stamp))
                ctx.detail("正在保存 $total/$total：$name")
                try {
                    File(target.dir, name).writeText(text, Charsets.UTF_8)
                    saved++
                } catch (t: Throwable) {
                    failures += "$name：${t.message ?: t.javaClass.simpleName}"
                }
            }
        } catch (c: CancellationException) {
            throw TaskCancelledException("已取消接收（已保存 $saved 项）")
        }

        if (saved == 0 && failures.isNotEmpty()) {
            throw IOException("接收失败：${failures.first()}")
        }
        val message = buildString {
            append("已接收 $saved 项到「${target.label}」")
            if (failures.isNotEmpty()) append("，失败 ${failures.size} 项")
            if (!target.isPublic) append("（未授权所有文件访问，已存到应用专属目录）")
        }
        return TaskResult(message = message)
    }

    private fun openUriInput(context: Context, uri: Uri): InputStream? =
        if (uri.scheme.equals("file", ignoreCase = true)) {
            uri.path?.let { File(it).inputStream() }
        } else {
            context.contentResolver.openInputStream(uri)
        }
}
