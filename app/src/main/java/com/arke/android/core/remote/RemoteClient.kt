package com.arke.android.core.remote

import android.content.Context
import com.arke.android.core.storage.RemoteNode
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.nativebridge.NativeRemoteEntry
import com.arke.android.nativebridge.NativeRemoteResult
import java.io.File

/**
 * 网络模块的进程级初始化：known_hosts 放在应用私有目录，下载缓存放在 cacheDir/remote。
 * 由 MainActivity 在启动时调用一次（不访问网络）。
 */
object RemoteSession {
    @Volatile
    private var cacheDirectory: File? = null

    @Volatile
    private var ready: Boolean = false

    val isReady: Boolean get() = ready

    fun init(context: Context): NativeRemoteResult {
        val app = context.applicationContext
        val knownHosts = File(app.filesDir, "remote/known_hosts")
        val cache = File(app.cacheDir, "remote")
        cacheDirectory = cache
        val result = ArkeNative.remoteInit(knownHosts.absolutePath, cache.absolutePath)
        ready = result.ok
        return result
    }

    /** 本地上传临时文件与缓存副本所在目录。 */
    fun cacheDir(): File = cacheDirectory ?: error("网络模块尚未初始化")

    fun uploadTempDir(): File = File(cacheDir(), "upload").apply { mkdirs() }
}

/**
 * 网络操作的统一入口：把 [NativeRemoteResult] 转成返回值或抛出带稳定错误码的 [RemoteException]。
 * 所有函数都会阻塞等待网络，必须在 IO 线程调用。
 */
object RemoteClient {
    fun connect(connection: RemoteConnection, password: String?): NativeRemoteResult =
        ArkeNative.remoteConnect(connection.rootUrl, password, connection.allowInsecure)

    fun list(url: String): List<NativeRemoteEntry> = require(ArkeNative.remoteList(url), "读取目录失败").items

    /** 查询单项属性；不存在返回 null，其余错误抛出。 */
    fun stat(url: String): NativeRemoteEntry? {
        val result = ArkeNative.remoteStat(url)
        if (result.ok) return result.entry
        if (result.errorCode == "not_found") return null
        throw failure(result, "读取属性失败")
    }

    fun mkdir(url: String) {
        require(ArkeNative.remoteMkdir(url), "无法新建文件夹")
    }

    fun createEmpty(url: String) {
        require(ArkeNative.remoteCreateEmpty(url), "无法新建文件")
    }

    fun rename(fromUrl: String, toUrl: String) {
        require(ArkeNative.remoteRename(fromUrl, toUrl), "重命名失败")
    }

    fun delete(url: String) {
        require(ArkeNative.remoteDelete(url), "删除失败")
    }

    /** 取远程文件到本地缓存（按修改时间 / 大小复用），返回缓存文件。 */
    fun fetch(url: String): File {
        val result = require(ArkeNative.remoteFetch(url), "下载文件失败")
        val path = result.file ?: throw RemoteException("other", null, "下载文件失败：没有返回缓存路径")
        return File(path)
    }

    fun download(url: String, localPath: String) {
        require(ArkeNative.remoteDownload(url, localPath), "下载失败")
    }

    fun upload(url: String, localPath: String) {
        require(ArkeNative.remoteUpload(url, localPath), "上传失败")
    }

    fun require(result: NativeRemoteResult, fallback: String): NativeRemoteResult {
        if (result.ok) return result
        throw failure(result, fallback)
    }

    fun failure(result: NativeRemoteResult, fallback: String): RemoteException =
        RemoteException(
            code = result.errorCode?.takeIf { it.isNotEmpty() } ?: "other",
            hostKey = result.hostKey,
            message = result.error?.takeIf { it.isNotBlank() } ?: fallback,
        )

    /** 把远程条目（相对父目录 URL）转成节点。 */
    fun node(parentUrl: String, entry: NativeRemoteEntry): RemoteNode = RemoteNode(
        url = RemoteUrls.join(parentUrl, entry.name),
        name = entry.name,
        isDirectory = entry.isDirectory,
        sizeBytes = if (entry.isDirectory) null else entry.size,
        modifiedAt = entry.modifiedAt.takeIf { it > 0 },
    )
}
