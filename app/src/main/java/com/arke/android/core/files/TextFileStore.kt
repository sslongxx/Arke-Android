package com.arke.android.core.files

import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.RemoteNode
import com.arke.android.core.storage.SafNode
import com.arke.android.core.storage.StorageNode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 编辑器读写文本走这里：本机先写同目录临时文件再替换（写一半失败不会损坏原文件），
 * SAF 走文档输出流覆盖。阻塞 IO，调用方放到 `Dispatchers.IO`。
 */
object TextFileStore {
    /**
     * 最多读 [limit] 字节；文件实际更长时返回 [limit] + 1 字节（调用方据此判断太大）。
     * 打不开返回 null。
     */
    fun readBytes(node: StorageNode, limit: Int): ByteArray? {
        val input = node.openInput() ?: return null
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() <= limit) {
                val want = minOf(buffer.size, limit + 1 - out.size())
                if (want <= 0) break
                val read = stream.read(buffer, 0, want)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    /** 节点当前是否可写：本机看权限位，SAF 看文档是否只读；远程乐观按可写处理（上传失败会报错）。 */
    fun isWritable(node: StorageNode): Boolean = when (node) {
        is LocalNode -> node.file.canWrite()
        is SafNode -> node.doc.canWrite()
        is RemoteNode -> true
    }

    /** 覆盖写入。 */
    fun writeBytes(node: StorageNode, bytes: ByteArray) {
        when (node) {
            is LocalNode -> writeLocal(node.file, bytes)
            is SafNode -> {
                val out = node.openOutput() ?: throw IOException("无法写入文件：${node.name}")
                out.use { it.write(bytes) }
            }

            // 远程文件：关闭输出流时整份上传；失败会抛出
            is RemoteNode -> {
                val out = node.openOutput() ?: throw IOException("无法写入文件：${node.name}")
                out.use { it.write(bytes) }
            }
        }
    }

    private fun writeLocal(file: File, bytes: ByteArray) {
        val dir = file.parentFile ?: throw IOException("找不到文件所在的文件夹")
        if (!dir.isDirectory) throw IOException("文件夹不存在：${dir.name}")
        val temp = File(dir, ".${file.name}.arke-save")
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.flush()
                runCatching { out.fd.sync() }
            }
            if (!temp.renameTo(file)) {
                // 某些文件系统不支持覆盖式重命名：退回直接写回原文件。
                FileOutputStream(file, false).use { it.write(bytes) }
                temp.delete()
            }
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }
}
