package com.arke.android.ui.browser

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.arke.android.core.index.IndexWork
import com.arke.android.nativebridge.ArkeNative
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全盘索引最多收录的条目数：超过后不再进入更深目录，避免把手机存储整个吞掉。 */
private const val INDEX_MAX_ITEMS = 300_000

// ───────────── 全盘索引 ─────────────

/** 确保索引服务覆盖当前授权范围：授权后是内部存储 + 可移除卷，未授权时只有应用专属目录。 */
internal fun BrowserViewModel.ensureIndex() {
    if (!ArkeNative.isLoaded) return
    val app = getApplication<Application>()
    // 交给 WorkManager 的一次性任务守到扫描结束：应用切后台后也能把缓存写完
    IndexWork.runSoon(app)
    val granted = _state.value.permissionGranted
    viewModelScope.launch {
        val outcome = withContext(Dispatchers.IO) {
            val volumes = repo.indexVolumes(granted)
            val dir = File(app.filesDir, "index").apply { mkdirs() }
            val cache = File(dir, "index.bin").absolutePath
            val ok = ArkeNative.indexStart(cache, volumes.map { it.second.absolutePath }.toTypedArray(), INDEX_MAX_ITEMS)
            if (ok) volumes.joinToString("、") { it.first } else null
        }
        if (outcome != null) {
            _state.update { it.copy(indexRootsLabel = outcome) }
            pollIndexStatus()
        }
    }
}

/** 读一次索引状态（轻量，可在界面线程外随时调用）。 */
internal fun BrowserViewModel.pollIndexStatus() {
    if (!ArkeNative.isLoaded) return
    viewModelScope.launch {
        applyIndexStatus()
    }
}

internal suspend fun BrowserViewModel.applyIndexStatus() {
    val status = withContext(Dispatchers.IO) { ArkeNative.indexStatus() } ?: return
    if (!status.active) return
    _state.update {
        it.copy(
            indexReady = status.ready,
            indexCount = status.count,
            indexScanning = status.scanning != null,
            indexScanned = status.scanning ?: 0L,
            indexLive = status.live,
            indexPartial = status.partial,
        )
    }
}

/** 后台定时刷新索引状态：全盘搜索页里快一些，平时慢一些。 */
internal fun BrowserViewModel.startIndexPolling() {
    if (!ArkeNative.isLoaded) return
    viewModelScope.launch {
        while (isActive) {
            val searching = panes.values.any { it.state.value.searchOpen && it.state.value.searchGlobal }
            delay(if (searching) 500 else 4000)
            applyIndexStatus()
        }
    }
}

/** 手动重建全盘索引（后台遍历，当前索引在重建完成前仍可查询）。 */
internal fun BrowserViewModel.rebuildIndex() {
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) { ArkeNative.indexRebuild() }
        lastUndo = null
        _state.update { it.copy(message = if (ok) "已开始重建全盘索引" else "全盘索引暂不可用", canUndo = false) }
        if (ok) {
            delay(150)
            applyIndexStatus()
        }
    }
}
