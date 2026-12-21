package com.arke.android.core.task

import com.arke.android.core.storage.Entry
import com.arke.android.core.files.FileNames
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.NodeIo
import com.arke.android.nativebridge.ArkeNative
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 由界面直接提交给 [TaskManager] 的任务构造器（与界面状态无关的操作）。 */
object TaskOperations {
    /**
     * 解压一个本机压缩包到它旁边的同名文件夹。原生解压只有一个后台实例，
     * 串行队列保证同一时间只跑一个解压任务；取消时通知原生线程并等它收尾。
     */
    fun extract(entry: Entry): TaskSpec = TaskSpec(
        kind = TaskKind.EXTRACT,
        title = "解压「${entry.name}」",
    ) { ctx -> runExtract(entry, ctx) }

    private suspend fun runExtract(entry: Entry, ctx: TaskScope): TaskResult {
        val localFile = (entry.node as? LocalNode)?.file
            ?: throw IOException("只能解压本机文件")
        val parent = entry.node.parent() ?: throw IOException("找不到压缩包所在文件夹")
        val folderName = NodeIo.uniqueName(parent, FileNames.archiveFolderName(entry.name))
        val destNode = parent.createDirectory(folderName)
        val destFile = (destNode as? LocalNode)?.file
        if (destFile == null) {
            runCatching { destNode.delete() }
            throw IOException("只能解压到本机文件夹")
        }
        val start = ArkeNative.archiveExtractStart(localFile.absolutePath, destFile.absolutePath)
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
}
