package com.arke.android.core.files

import com.arke.android.core.storage.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** 属性页用的只读检查：文件 SHA-256、文件夹条目数与总大小。全部可取消。 */
object FileInspect {
    private const val BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_STEP = 1024L * 1024L

    /** 流式计算 SHA-256；[onProgress] 回调已读字节数（每约 1MB 一次），协程取消会立刻停下。 */
    suspend fun sha256(node: StorageNode, onProgress: (Long) -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = node.openInput() ?: throw IOException("无法读取：${node.name}")
        input.use { stream ->
            val buffer = ByteArray(BUFFER_SIZE)
            var total = 0L
            var reported = 0L
            while (true) {
                coroutineContext.ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                total += read
                if (total - reported >= PROGRESS_STEP) {
                    reported = total
                    onProgress(total)
                }
            }
            onProgress(total)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 递归统计文件夹里的条目数（含子目录与文件）与文件总字节数。 */
    suspend fun directorySummary(node: StorageNode, onProgress: (Long) -> Unit = {}): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        val queue = ArrayDeque<StorageNode>()
        queue.add(node)
        var scanned = 0
        while (queue.isNotEmpty()) {
            coroutineContext.ensureActive()
            val dir = queue.removeFirst()
            val children = runCatching { dir.list(showHidden = true) }.getOrElse { emptyList() }
            for (child in children) {
                count++
                if (child.isDirectory) {
                    queue.add(child)
                } else {
                    bytes += child.sizeBytes ?: 0L
                }
            }
            scanned++
            if (scanned % 20 == 0) onProgress(count.toLong())
        }
        onProgress(count.toLong())
        return count to bytes
    }
}
