package com.arke.android.core.storage


import android.content.Context
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 统一的本机文件节点：把「真实路径（File）」和「SAF 授权文档（DocumentFile）」收在同一个接口后面，
 * 目录浏览、文件操作、回收站、分享都只依赖这一层，不再到处分支。
 * 所有方法都是阻塞 IO，调用方放到 `Dispatchers.IO`。
 */
sealed interface StorageNode {
    val name: String
    val isDirectory: Boolean
    val sizeBytes: Long?
    val modifiedAt: Long?
    /** 在当前会话内稳定的标识，用于多选。 */
    val key: String
    /** 展示给用户的位置文字（路径 / SAF URI）。 */
    val locationLabel: String

    fun exists(): Boolean
    fun list(showHidden: Boolean): List<StorageNode>
    fun child(name: String): StorageNode?
    fun parent(): StorageNode?
    fun createDirectory(name: String): StorageNode
    fun createFile(name: String): StorageNode
    fun openInput(): InputStream?
    fun openOutput(append: Boolean = false): OutputStream?
    fun delete(): Boolean
    fun rename(newName: String): StorageNode?
}

/** 本机真实路径：内部存储、SD 卡、应用专属目录。 */
data class LocalNode(val file: File) : StorageNode {
    private class StatInfo(val dir: Boolean, val regular: Boolean, val size: Long, val mtimeMs: Long)

    /**
     * 一次 stat 读全「是否目录 / 大小 / 修改时间」。
     * 以前 [isDirectory]、[sizeBytes]（isFile + length）、[modifiedAt] 各调一次 File API，
     * 构造一个 Entry 要 4 次 stat；20,000 项的目录在真机 FUSE 上要 1.4 秒以上。
     * stat 失败（文件已不在 / 无权限）时退回 File 的行为，和以前一致。
     */
    private val stat: StatInfo? by lazy {
        runCatching {
            val st = Os.stat(file.path)
            val type = (st.st_mode.toInt() and OsConstants.S_IFMT)
            StatInfo(
                dir = type == OsConstants.S_IFDIR,
                regular = type == OsConstants.S_IFREG,
                size = st.st_size,
                mtimeMs = st.st_mtime * 1000L,
            )
        }.getOrNull()
    }

    override val name: String get() = file.name.ifEmpty { file.absolutePath }
    override val isDirectory: Boolean get() = stat?.dir ?: file.isDirectory
    override val sizeBytes: Long? get() = stat?.let { if (it.regular) it.size else null }
    override val modifiedAt: Long? get() = stat?.mtimeMs?.takeIf { it > 0 }
    override val key: String get() = "local:${file.absolutePath}"
    override val locationLabel: String get() = file.absolutePath

    override fun exists(): Boolean = file.exists()

    override fun list(showHidden: Boolean): List<StorageNode> =
        file.listFiles().orEmpty()
            .filter { showHidden || !it.name.startsWith(".") }
            .map { LocalNode(it) }

    override fun child(name: String): StorageNode? =
        File(file, name).let { if (it.exists()) LocalNode(it) else null }

    override fun parent(): StorageNode? = file.parentFile?.let { LocalNode(it) }

    override fun createDirectory(name: String): StorageNode {
        val target = File(file, name)
        if (!target.mkdirs() && !target.isDirectory) throw IOException("无法创建文件夹：$name")
        return LocalNode(target)
    }

    override fun createFile(name: String): StorageNode {
        val target = File(file, name)
        if (!target.createNewFile() && !target.isFile) throw IOException("无法创建文件：$name")
        return LocalNode(target)
    }

    override fun openInput(): InputStream? = if (file.isFile) FileInputStream(file) else null

    override fun openOutput(append: Boolean): OutputStream = FileOutputStream(file, append)

    override fun delete(): Boolean =
        if (file.isDirectory) file.deleteRecursively() else file.delete()

    override fun rename(newName: String): StorageNode? {
        val dest = File(file.parentFile, newName)
        return if (file.renameTo(dest)) LocalNode(dest) else null
    }
}

/** SAF 文档树里的一项；`segments` 是从授权树根到本节点的路径分段，用于还原与定位父目录。 */
class SafNode(
    private val context: Context,
    val doc: DocumentFile,
    val treeUri: Uri,
    val segments: List<String> = emptyList(),
) : StorageNode {
    override val name: String get() = doc.name ?: "（未命名）"
    override val isDirectory: Boolean get() = doc.isDirectory
    override val sizeBytes: Long? get() = if (isDirectory) null else doc.length().takeIf { it >= 0 }
    override val modifiedAt: Long? get() = doc.lastModified().takeIf { it > 0 }
    override val key: String get() = "saf:${doc.uri}"
    override val locationLabel: String get() = "SAF · ${doc.uri}"

    override fun exists(): Boolean = doc.exists()

    override fun list(showHidden: Boolean): List<StorageNode> =
        doc.listFiles().orEmpty()
            .filter { showHidden || !(it.name ?: "").startsWith(".") }
            .map { SafNode(context, it, treeUri, segments + (it.name ?: "")) }

    override fun child(name: String): StorageNode? {
        val found = doc.findFile(name) ?: return null
        return SafNode(context, found, treeUri, segments + name)
    }

    override fun parent(): StorageNode? {
        if (segments.isEmpty()) return null
        val parentSegments = segments.dropLast(1)
        val parentDoc = resolveSaf(context, treeUri, parentSegments) ?: return null
        return SafNode(context, parentDoc, treeUri, parentSegments)
    }

    override fun createDirectory(name: String): StorageNode {
        val created = doc.createDirectory(name) ?: throw IOException("无法创建文件夹：$name")
        return SafNode(context, created, treeUri, segments + name)
    }

    override fun createFile(name: String): StorageNode {
        val created = doc.createFile(mimeOf(name), name) ?: throw IOException("无法创建文件：$name")
        return SafNode(context, created, treeUri, segments + name)
    }

    override fun openInput(): InputStream? = context.contentResolver.openInputStream(doc.uri)

    override fun openOutput(append: Boolean): OutputStream? = context.contentResolver
        .openOutputStream(doc.uri, if (append) "wa" else "wt")

    override fun delete(): Boolean = doc.delete()

    override fun rename(newName: String): StorageNode? {
        if (!doc.renameTo(newName)) return null
        // DocumentFile.renameTo 内部会把自身的 uri 更新为改名后的文档
        return SafNode(context, doc, treeUri, segments.dropLast(1) + newName)
    }
}

private fun mimeOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

/** 给系统播放器、分享、打开方式用的 content:// 地址；本机路径通过 FileProvider 临时授权。 */
fun StorageNode.contentUri(context: Context): Uri? = when (this) {
    is LocalNode -> runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

    is SafNode -> doc.uri

    // 远程文件先在缓存里取一份副本（阻塞网络操作，调用方要放在 IO 线程）
    is RemoteNode -> runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedFile())
    }.getOrNull()
}

/** 从授权树根按分段走到目标目录；任一段不存在返回 null。 */
fun resolveSaf(context: Context, treeUri: Uri, segments: List<String>): DocumentFile? {
    var doc: DocumentFile = DocumentFile.fromTreeUri(context, treeUri) ?: return null
    for (segment in segments) {
        doc = doc.findFile(segment) ?: return null
    }
    return doc
}
