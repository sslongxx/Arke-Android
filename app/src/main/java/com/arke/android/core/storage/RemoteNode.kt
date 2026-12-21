package com.arke.android.core.storage

import com.arke.android.core.remote.RemoteClient
import com.arke.android.core.remote.RemoteException
import com.arke.android.core.remote.RemoteSession
import com.arke.android.core.remote.RemoteUrls
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * 网络位置上的一个文件或文件夹（SFTP / WebDAV / FTP）：URL 是它唯一的身份，
 * 所有读写都经 [RemoteClient] 同步调用原生层（必须在 IO 线程使用）。
 *
 * - 读取：先取到本机缓存（按修改时间 / 大小复用）再当普通文件打开；
 * - 写入：先写到本地上传临时文件，关闭输出流时整体上传（失败会抛出）；
 * - 删除是永久删除，不进回收站。
 */
data class RemoteNode(
    val url: String,
    override val name: String,
    override val isDirectory: Boolean,
    override val sizeBytes: Long? = null,
    override val modifiedAt: Long? = null,
) : StorageNode {
    override val key: String get() = "remote:$url"
    override val locationLabel: String get() = url

    override fun exists(): Boolean = runCatching { RemoteClient.stat(url) != null }.getOrDefault(false)

    override fun list(showHidden: Boolean): List<StorageNode> {
        val entries = RemoteClient.list(url)
        return entries
            .filter { showHidden || !it.name.startsWith(".") }
            .map { RemoteClient.node(url, it) }
    }

    override fun child(name: String): StorageNode? {
        val childUrl = RemoteUrls.join(url, name)
        val entry = RemoteClient.stat(childUrl) ?: return null
        return RemoteNode(
            url = childUrl,
            name = entry.name.ifEmpty { name },
            isDirectory = entry.isDirectory,
            sizeBytes = if (entry.isDirectory) null else entry.size,
            modifiedAt = entry.modifiedAt.takeIf { it > 0 },
        )
    }

    override fun parent(): StorageNode? {
        val parentUrl = RemoteUrls.parent(url) ?: return null
        return RemoteNode(parentUrl, RemoteUrls.name(parentUrl), isDirectory = true)
    }

    override fun createDirectory(name: String): StorageNode {
        val childUrl = RemoteUrls.join(url, name)
        RemoteClient.mkdir(childUrl)
        return RemoteNode(childUrl, name, isDirectory = true)
    }

    override fun createFile(name: String): StorageNode {
        val childUrl = RemoteUrls.join(url, name)
        RemoteClient.createEmpty(childUrl)
        return RemoteNode(childUrl, name, isDirectory = false, sizeBytes = 0L)
    }

    /** 取远程文件到本机缓存并返回缓存文件（供预览 / 打开方式使用）。 */
    fun cachedFile(): File = RemoteClient.fetch(url)

    override fun openInput(): InputStream? {
        if (isDirectory) return null
        return FileInputStream(cachedFile())
    }

    override fun openOutput(append: Boolean): OutputStream {
        if (append) throw IOException("网络位置不支持追加写入")
        val temp = File(RemoteSession.uploadTempDir(), "upload-${UUID.randomUUID()}.part")
        val fileOut = FileOutputStream(temp)
        return object : FilterOutputStream(fileOut) {
            private var closed = false

            override fun close() {
                if (closed) return
                closed = true
                try {
                    flush()
                    fileOut.close()
                    RemoteClient.upload(url, temp.absolutePath)
                } finally {
                    runCatching { temp.delete() }
                }
            }
        }
    }

    override fun delete(): Boolean {
        RemoteClient.delete(url)
        return true
    }

    override fun rename(newName: String): StorageNode? {
        val parentUrl = RemoteUrls.parent(url) ?: RemoteUrls.origin(url)
        val destUrl = RemoteUrls.join(parentUrl, newName)
        RemoteClient.rename(url, destUrl)
        return copy(url = destUrl, name = newName)
    }

    companion object {
        /** 由完整 URL 建节点（不访问网络；属性未知时按目录处理）。 */
        fun fromUrl(
            url: String,
            name: String = RemoteUrls.name(url),
            isDirectory: Boolean = true,
            sizeBytes: Long? = null,
            modifiedAt: Long? = null,
        ): RemoteNode = RemoteNode(url, name, isDirectory, sizeBytes, modifiedAt)
    }
}

/** 把原生层的失败转成可读说明（并保留错误码，界面可据此弹密码框 / 指纹确认）。 */
fun RemoteException.readable(): String = message ?: "网络操作失败（$code）"
