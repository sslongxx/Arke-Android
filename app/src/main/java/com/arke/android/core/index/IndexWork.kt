package com.arke.android.core.index

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arke.android.core.storage.AllFilesAccess
import com.arke.android.core.storage.StorageRepository
import com.arke.android.nativebridge.ArkeNative
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 后台索引维护 Worker：启动（或复用）全盘索引服务，等增量扫描把缓存写完再结束。
 * 由 WorkManager 调度——任务运行期间系统会保活进程，应用退到后台也能继续把索引落盘。
 */
class IndexWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!ArkeNative.isLoaded) return Result.success()
        val context = applicationContext
        val granted = withContext(Dispatchers.IO) { AllFilesAccess.isGranted(context) }
        val roots = withContext(Dispatchers.IO) {
            StorageRepository(context).indexVolumes(granted).map { it.second.absolutePath }
        }
        if (roots.isEmpty()) return Result.success()
        val dir = File(context.filesDir, "index").apply { mkdirs() }
        val cache = File(dir, "index.bin").absolutePath
        val started = withContext(Dispatchers.IO) {
            ArkeNative.indexStart(cache, roots.toTypedArray(), MAX_ITEMS)
        }
        if (!started) return Result.retry()
        val deadline = System.currentTimeMillis() + MAX_WAIT_MS
        while (currentCoroutineContext().isActive && System.currentTimeMillis() < deadline) {
            val status = withContext(Dispatchers.IO) { ArkeNative.indexStatus() }
            if (status != null && status.active && status.ready && status.scanning == null) {
                return Result.success()
            }
            delay(POLL_MS)
        }
        // 超时或任务被系统取消：交给下一次定期任务继续，不在这里重试消耗电量
        return Result.success()
    }

    private companion object {
        const val MAX_ITEMS = 300_000
        const val POLL_MS = 1000L
        const val MAX_WAIT_MS = 8 * 60 * 1000L
    }
}

/** 索引后台任务的调度入口：12 小时一次定期刷新 + 按需的一次性「守到扫描结束」任务。 */
object IndexWork {
    private const val PERIODIC_NAME = "arke_index_periodic"
    private const val SOON_NAME = "arke_index_soon"
    private const val PERIOD_HOURS = 12L

    /** 注册唯一的定期后台索引（已存在则保留）。在 MainActivity 启动时调用。 */
    fun schedule(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<IndexWorker>(
                PERIOD_HOURS,
                TimeUnit.HOURS,
                1,
                TimeUnit.HOURS,
            ).setConstraints(constraints).build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    /** 应用内索引刚开始时调用：交给 WorkManager 的一次性任务等待扫描完成，切后台/锁屏也能写完缓存。 */
    fun runSoon(context: Context) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<IndexWorker>().build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(SOON_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
