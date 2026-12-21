package com.arke.android.core.storage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** 一个已挂载的可移除存储卷（SD 卡 / U 盘）；`path` 是挂载根目录，也是卷的稳定标识。 */
data class VolumeInfo(val path: String, val label: String)

/** 可移除存储卷的挂载变化：插入 / 移除。 */
sealed interface VolumeChange {
    data class Mounted(val volume: VolumeInfo) : VolumeChange
    data class Unmounted(val volume: VolumeInfo) : VolumeChange
}

/** 两次卷快照的差异；纯逻辑，方便单元测试。 */
object VolumeDiff {
    fun compute(before: List<VolumeInfo>, after: List<VolumeInfo>): List<VolumeChange> {
        val oldPaths = before.mapTo(HashSet()) { it.path }
        val newPaths = after.mapTo(HashSet()) { it.path }
        val out = mutableListOf<VolumeChange>()
        before.filter { it.path !in newPaths }.forEach { out += VolumeChange.Unmounted(it) }
        after.filter { it.path !in oldPaths }.forEach { out += VolumeChange.Mounted(it) }
        return out
    }
}

/**
 * `path` 是否等于 `root` 或位于其下；按路径分隔符判断，
 * 避免 `/storage/AB` 误匹配 `/storage/ABC`。末尾多余的 `/` 会被忽略。
 */
fun isPathUnder(path: String, root: String): Boolean {
    val base = root.trimEnd('/')
    if (base.isEmpty()) return false
    val target = path.trimEnd('/')
    return target == base || target.startsWith("$base/")
}

/**
 * 按 [shouldRemove] 摘掉位置栈里的位置；全部被摘掉时退回「存储位置」。
 * 没有变化时原样返回传入的列表（调用方可用引用相等判断是否有变化）。
 */
fun pruneStack(places: List<Place>, shouldRemove: (Place) -> Boolean): List<Place> {
    val kept = places.filterNot(shouldRemove)
    if (kept.size == places.size) return places
    return kept.ifEmpty { listOf(Place.Volumes) }
}

/** 把位置栈里落在被移除卷 [root] 上的位置全部摘掉（见 [pruneStack]）。 */
fun pruneVolumeFromStack(places: List<Place>, root: String): List<Place> = pruneStack(places) { place ->
    val node = (place as? Place.Folder)?.node as? LocalNode ?: return@pruneStack false
    isPathUnder(node.file.absolutePath, root)
}

/**
 * 可移除存储卷的枚举。Android 11+ 走 `StorageManager.storageVolumes`（能拿到系统给出的卷名），
 * Android 8–10 从应用的外部目录反推可移除卷根路径。
 */
object StorageVolumes {
    /** 当前已挂载的可移除卷（不含内部存储）。 */
    fun mounted(context: Context): List<VolumeInfo> {
        val primaryPath = primaryPath()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = ContextCompat.getSystemService(context, StorageManager::class.java) ?: return emptyList()
            return sm.storageVolumes.mapNotNull { v ->
                if (v.isPrimary) return@mapNotNull null
                if (v.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
                val dir = runCatching { v.directory }.getOrNull() ?: return@mapNotNull null
                if (dir.absolutePath == primaryPath) return@mapNotNull null
                val label = v.getDescription(context)?.takeIf { it.isNotBlank() } ?: "可移除存储"
                VolumeInfo(dir.absolutePath, label)
            }.distinctBy { it.path }
        }
        return context.getExternalFilesDirs(null)
            .filterNotNull()
            .map { it.absolutePath.substringBefore("/Android/data") }
            .filter { it.isNotEmpty() && it != primaryPath && File(it).exists() }
            .distinct()
            .map { VolumeInfo(it, "可移除存储") }
    }

    private fun primaryPath(): String =
        @Suppress("DEPRECATION") Environment.getExternalStorageDirectory().absolutePath
}

/**
 * 监听 SD 卡 / U 盘热插拔。Android 11+ 使用 `StorageManager.registerStorageVolumeCallback`，
 * 所有版本同时挂一个动态广播接收器兜底（MEDIA_MOUNTED / UNMOUNTED / EJECT / REMOVED 等）。
 *
 * 每次收到信号后延迟 [DEBOUNCE_MS] 再取一次「已挂载可移除卷」快照，与上一次快照做差集：
 * 只有差异非空才回调 [onChange]，因此系统连发多个广播、回调与广播同时到达都不会重复通知。
 * 回调在主线程，快照计算在独立的后台线程。
 */
class StorageWatcher(
    context: Context,
    private val onChange: (List<VolumeChange>) -> Unit,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { refreshNow() }
    private var known: List<VolumeInfo> = emptyList()
    private var started = false
    private var io: ExecutorService? = null
    private var generation = 0

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = schedule()
    }

    private val volumeCallback: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) = schedule()
        }
    } else {
        null
    }

    /** 记下当前卷快照并开始监听；重复调用无副作用。 */
    fun start() {
        if (started) return
        started = true
        io = Executors.newSingleThreadExecutor { r ->
            Thread(r, "arke-volume-watch").apply { isDaemon = true }
        }
        known = StorageVolumes.mounted(appContext)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addAction(Intent.ACTION_MEDIA_UNMOUNTABLE)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = ContextCompat.getSystemService(appContext, StorageManager::class.java)
            val cb = volumeCallback as? StorageManager.StorageVolumeCallback
            if (sm != null && cb != null) {
                sm.registerStorageVolumeCallback(ContextCompat.getMainExecutor(appContext), cb)
            }
        }
    }

    /** 停止监听并释放资源；可再次 [start]。 */
    fun stop() {
        if (!started) return
        started = false
        generation++
        mainHandler.removeCallbacks(refreshRunnable)
        runCatching { appContext.unregisterReceiver(receiver) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = ContextCompat.getSystemService(appContext, StorageManager::class.java)
            val cb = volumeCallback as? StorageManager.StorageVolumeCallback
            if (sm != null && cb != null) {
                runCatching { sm.unregisterStorageVolumeCallback(cb) }
            }
        }
        io?.shutdownNow()
        io = null
    }

    private fun schedule() {
        if (!started) return
        mainHandler.removeCallbacks(refreshRunnable)
        mainHandler.postDelayed(refreshRunnable, DEBOUNCE_MS)
    }

    private fun refreshNow() {
        if (!started) return
        val exec = io ?: return
        val gen = ++generation
        exec.execute {
            val now = runCatching { StorageVolumes.mounted(appContext) }.getOrNull() ?: return@execute
            mainHandler.post {
                if (!started || gen != generation) return@post
                val changes = VolumeDiff.compute(known, now)
                if (changes.isEmpty()) return@post
                known = now
                onChange(changes)
            }
        }
    }

    companion object {
        private const val DEBOUNCE_MS = 300L
    }
}
