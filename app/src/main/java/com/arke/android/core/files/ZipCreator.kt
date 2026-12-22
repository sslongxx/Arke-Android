package com.arke.android.core.files

import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.NodeIo
import com.arke.android.core.storage.StorageNode

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 一次压缩的结果：写出的 zip 节点、名字、文件/文件夹数与原始字节数。 */
data class CompressOutcome(
    val node: StorageNode,
    val name: String,
    val files: Int,
    val dirs: Int,
    val bytes: Long,
)

/**
 * 把选中的文件/文件夹压成 zip。纯 Kotlin 流式实现，可取消、可显示字节进度；失败或取消会删掉半成品。
 * 压缩策略与上游 Arke 对齐：预压缩格式直接存储，其余文件取开头 64 KB 试压，省不到 5% 也不压缩。
 */
object ZipCreator {
    private const val BUFFER_SIZE = 128 * 1024
    private const val REPORT_BYTES = 512L * 1024L

    private data class Item(val node: StorageNode, val zipPath: String, val isDir: Boolean)

    /** 每读够 [REPORT_BYTES] 汇报一次进度，避免每个缓冲都回调界面。 */
    private class Progress(
        private val total: Long,
        private val onProgress: (done: Long, total: Long, current: String) -> Unit,
    ) {
        private var written = 0L
        private var lastReport = 0L

        fun advance(bytes: Int, name: String) {
            written += bytes
            if (written - lastReport >= REPORT_BYTES) {
                lastReport = written
                onProgress(written, total, name)
            }
        }
    }

    suspend fun create(
        sources: List<Entry>,
        destFolder: StorageNode,
        desiredName: String,
        onProgress: (done: Long, total: Long, current: String) -> Unit = { _, _, _ -> },
    ): CompressOutcome = withContext(Dispatchers.IO) {
        if (sources.isEmpty()) throw IOException("没有要压缩的项目")
        val targetName = NodeIo.uniqueName(destFolder, desiredName)
        val items = mutableListOf<Item>()
        val visitedDirs = mutableSetOf<String>()
        for (entry in sources) {
            coroutineContext.ensureActive()
            collect(entry.node, entry.name, items, visitedDirs)
        }
        val totalBytes = items.sumOf { item ->
            if (item.isDir) 0L else (item.node.sizeBytes ?: 0L)
        }
        val created = destFolder.createFile(targetName)
        val output = created.openOutput(false) ?: throw IOException("无法写入：$targetName")
        var files = 0
        var dirs = 0
        try {
            ZipOutputStream(BufferedOutputStream(output, BUFFER_SIZE)).use { zip ->
                val buffer = ByteArray(BUFFER_SIZE)
                val sampleBuffer = ByteArray(ZipCompression.SAMPLE_BYTES)
                val progress = Progress(totalBytes, onProgress)
                for (item in items) {
                    coroutineContext.ensureActive()
                    val time = item.node.modifiedAt ?: System.currentTimeMillis()
                    if (item.isDir) {
                        addDirectory(zip, item.zipPath, time)
                        dirs++
                        continue
                    }
                    val input = item.node.openInput() ?: throw IOException("无法读取：${item.node.name}")
                    input.use { stream ->
                        writeFile(zip, item, time, stream, buffer, sampleBuffer, progress)
                    }
                    files++
                }
                zip.finish()
            }
            onProgress(totalBytes, totalBytes, targetName)
            CompressOutcome(
                node = destFolder.child(targetName) ?: created,
                name = targetName,
                files = files,
                dirs = dirs,
                bytes = totalBytes,
            )
        } catch (t: Throwable) {
            // 失败或取消：删掉半成品 zip
            runCatching { output.close() }
            runCatching { created.delete() }
            throw t
        }
    }

    private fun addDirectory(zip: ZipOutputStream, zipPath: String, time: Long) {
        val entry = ZipEntry(zipPath.trimEnd('/') + "/")
        entry.time = time
        zip.putNextEntry(entry)
        zip.closeEntry()
    }

    private suspend fun writeFile(
        zip: ZipOutputStream,
        item: Item,
        time: Long,
        stream: InputStream,
        buffer: ByteArray,
        sampleBuffer: ByteArray,
        progress: Progress,
    ) {
        // 先读开头一小段作为样本判断值不值得 deflate；样本随后直接写进条目，
        // 不解压、不重开文件（SAF 与网络位置只读一次）。
        val sample = readSample(stream, sampleBuffer)
        val deflate = sample.isEmpty() || (
            !ZipCompression.isPrecompressed(item.node.name) && ZipCompression.worthDeflating(sample)
            )
        val entry = ZipEntry(item.zipPath)
        entry.time = time
        zip.setLevel(if (deflate) Deflater.DEFAULT_COMPRESSION else Deflater.NO_COMPRESSION)
        try {
            zip.putNextEntry(entry)
            if (sample.isNotEmpty()) {
                zip.write(sample)
                progress.advance(sample.size, item.node.name)
            }
            while (true) {
                coroutineContext.ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                zip.write(buffer, 0, read)
                progress.advance(read, item.node.name)
            }
            zip.closeEntry()
        } finally {
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)
        }
    }

    /** 尽量读满 [buffer]；文件比样本短时返回截短的副本（不把剩余未读部分写进 zip）。 */
    private suspend fun readSample(stream: InputStream, buffer: ByteArray): ByteArray {
        var len = 0
        while (len < buffer.size) {
            coroutineContext.ensureActive()
            val read = stream.read(buffer, len, buffer.size - len)
            if (read < 0) break
            len += read
        }
        return if (len == buffer.size) buffer else buffer.copyOf(len)
    }

    private suspend fun collect(
        node: StorageNode,
        zipPath: String,
        out: MutableList<Item>,
        visitedDirs: MutableSet<String>,
    ) {
        coroutineContext.ensureActive()
        if (node is LocalNode && runCatching { Files.isSymbolicLink(node.file.toPath()) }.getOrDefault(false)) {
            return
        }
        if (!node.isDirectory) {
            out += Item(node, zipPath, isDir = false)
            return
        }
        val dirKey = if (node is LocalNode) {
            runCatching { node.file.canonicalPath }.getOrDefault(node.file.absolutePath)
        } else {
            node.key
        }
        if (!visitedDirs.add(dirKey)) return
        out += Item(node, zipPath, isDir = true)
        val children = runCatching { node.list(showHidden = true) }.getOrElse { emptyList() }
        for (child in children) {
            collect(child, "$zipPath/${child.name}", out, visitedDirs)
        }
    }
}
