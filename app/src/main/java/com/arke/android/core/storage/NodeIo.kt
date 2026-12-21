package com.arke.android.core.storage

import com.arke.android.core.files.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** 节点之间的复制、命名冲突处理与文件名校验。全部是阻塞 IO，调用方放到 `Dispatchers.IO`。 */
object NodeIo {
    private const val BUFFER_SIZE = 64 * 1024

    /**
     * 把 [source] 复制到 [dest] 目录下，名字用 [targetName]。
     * 目录递归复制；取消或失败时会清掉已创建的这一份，不留半成品。
     * [onBytes] 按约 1 MB 的步长报告累计已复制字节数（跨目录累计）。
     */
    suspend fun copyNode(
        source: StorageNode,
        dest: StorageNode,
        targetName: String,
        onProgress: (String) -> Unit = {},
        onBytes: ((Long) -> Unit)? = null,
    ) {
        val counter = LongArray(1)
        copyNodeRec(source, dest, targetName, onProgress, onBytes, counter)
    }

    private suspend fun copyNodeRec(
        source: StorageNode,
        dest: StorageNode,
        targetName: String,
        onProgress: (String) -> Unit,
        onBytes: ((Long) -> Unit)?,
        counter: LongArray,
    ) {
        coroutineContext.ensureActive()
        if (source.isDirectory) {
            onProgress(targetName)
            val dir = dest.createDirectory(targetName)
            try {
                for (child in source.list(showHidden = true)) {
                    copyNodeRec(child, dir, child.name, onProgress, onBytes, counter)
                }
            } catch (t: Throwable) {
                dir.delete()
                throw t
            }
        } else {
            onProgress(targetName)
            val target = dest.createFile(targetName)
            try {
                copyStreams(source, target, onBytes, counter)
            } catch (t: Throwable) {
                target.delete()
                throw t
            }
        }
    }

    /** 流式复制一个文件，64KB 缓冲并按块检查取消；[onBytes] 约每 1MB 报告一次累计字节。 */
    suspend fun copyStreams(
        source: StorageNode,
        target: StorageNode,
        onBytes: ((Long) -> Unit)? = null,
        counter: LongArray = LongArray(1),
    ): Long {
        val input = source.openInput() ?: throw IOException("无法读取：${source.name}")
        val output = target.openOutput(false) ?: throw IOException("无法写入：${target.name}")
        input.use { src ->
            output.use { dst ->
                val buffer = ByteArray(BUFFER_SIZE)
                var total = 0L
                var reported = counter[0]
                while (true) {
                    coroutineContext.ensureActive()
                    val read = src.read(buffer)
                    if (read < 0) break
                    dst.write(buffer, 0, read)
                    total += read
                    counter[0] += read
                    if (onBytes != null && counter[0] - reported >= 1024L * 1024L) {
                        reported = counter[0]
                        onBytes(counter[0])
                    }
                }
                dst.flush()
                if (onBytes != null && counter[0] != reported) onBytes(counter[0])
                return total
            }
        }
    }

    /** 目录下没有同名项时直接用 [desired]，否则依次尝试 "名字 (1).扩展名"。 */
    fun uniqueName(parent: StorageNode, desired: String): String {
        if (parent.child(desired) == null) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$ext"
            if (parent.child(candidate) == null) return candidate
            index++
        }
    }

    /** 返回错误文案；合法返回 null。 */
    fun validateFileName(raw: String): String? {
        val name = raw.trim()
        return when {
            name.isEmpty() -> "名称不能为空"
            name == "." || name == ".." -> "名称无效"
            name.any { it == '/' || it == '\u0000' } -> "名称不能包含 /"
            else -> null
        }
    }
}
