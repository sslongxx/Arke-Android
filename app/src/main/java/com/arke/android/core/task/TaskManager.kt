package com.arke.android.core.task

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.arke.android.core.storage.ConflictDecision
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 应用级任务中心：所有耗时的文件操作（复制/移动/回收站/压缩/解压）排成一个串行队列，
 * 脱离界面生命周期运行；负责通知、冲突应答、以及进程被杀后的中断记录。
 *
 * 状态修改集中在主线程（[mainScope]），执行体在 IO 线程；进度回调从 IO 线程投递回主线程。
 */
class TaskManager private constructor(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _tasks = MutableStateFlow<List<FileTask>>(emptyList())
    val tasks: StateFlow<List<FileTask>> = _tasks.asStateFlow()

    private val _events = MutableSharedFlow<TaskFinished>(extraBufferCapacity = 64)
    val events = _events.asSharedFlow()

    /** 通知点击「任务」时递增的请求计数，界面据此打开任务面板。 */
    private val _panelRequests = MutableStateFlow(0)
    val panelRequests: StateFlow<Int> = _panelRequests.asStateFlow()

    /** 冷启动时发现上一次有未完成的任务；界面提示一次后清零。 */
    private val _interruptedNotice = MutableStateFlow(0)
    val interruptedNotice: StateFlow<Int> = _interruptedNotice.asStateFlow()

    private val idLock = Any()
    private var nextId = 1L

    private val queue = ArrayDeque<Long>()
    private val specs = HashMap<Long, TaskSpec>()
    private var currentId: Long? = null
    private var currentJob: Job? = null
    private var currentCancelNote: String? = null

    @Volatile
    private var conflictDeferred: CompletableDeferred<ConflictDecision?>? = null

    @Volatile
    private var conflictAll: ConflictDecision? = null

    private var serviceStarted = false
    private var lastNotifyAt = 0L
    private var pendingNotify: Job? = null

    init {
        TaskNotifications.createChannels(appContext)
        recoverInterrupted()
    }

    // ───────────── 对外接口 ─────────────

    fun submit(spec: TaskSpec): Long {
        val id = synchronized(idLock) { nextId++ }
        mainScope.launch { enqueue(id, spec) }
        return id
    }

    fun cancel(taskId: Long) {
        mainScope.launch { cancelInternal(taskId) }
    }

    fun respondConflict(taskId: Long, decision: ConflictDecision?, applyAll: Boolean) {
        mainScope.launch {
            if (currentId != taskId) return@launch
            val task = find(taskId) ?: return@launch
            if (task.status != TaskStatus.WAITING_CONFLICT) return@launch
            if (decision != null && applyAll) conflictAll = decision
            val deferred = conflictDeferred
            conflictDeferred = null
            if (deferred != null && !deferred.isCompleted) deferred.complete(decision)
        }
    }

    fun clearFinished() {
        mainScope.launch {
            _tasks.update { list -> list.filter { it.status.isActive } }
        }
    }

    fun hasActive(): Boolean = _tasks.value.any { it.status.isActive }

    fun requestOpenPanel() {
        _panelRequests.update { it + 1 }
    }

    fun consumeInterruptedNotice() {
        _interruptedNotice.value = 0
    }

    // ───────────── 服务生命周期回调（均在主线程） ─────────────

    fun activeNotificationForService(): android.app.Notification {
        val active = _tasks.value.firstOrNull { it.status.isActive }
        return if (active != null) {
            TaskNotifications.buildActive(appContext, active, queuedCount())
        } else {
            TaskNotifications.buildIdle(appContext)
        }
    }

    /** Android 15+：dataSync 前台服务运行时长用完。 */
    fun onServiceTimeout() {
        mainScope.launch {
            val note = "系统限制了后台任务时长，任务已取消"
            currentId?.let { cancelInternal(it, note) }
            val queuedIds = _tasks.value.filter { it.status == TaskStatus.QUEUED }.map { it.id }
            queuedIds.forEach { cancelInternal(it, note) }
            stopService()
        }
    }

    fun onServiceDestroyed() {
        mainScope.launch {
            serviceStarted = false
            pendingNotify?.cancel()
            pendingNotify = null
            runCatching {
                NotificationManagerCompat.from(appContext).cancel(TaskNotifications.ACTIVE_NOTIF_ID)
            }
        }
    }

    // ───────────── 队列调度 ─────────────

    private fun enqueue(id: Long, spec: TaskSpec) {
        specs[id] = spec
        queue.addLast(id)
        _tasks.update { list ->
            (list + FileTask(id = id, kind = spec.kind, title = spec.title)).sortedBy { it.id }
        }
        persistActive()
        pump()
        notifyActiveThrottled(force = true)
    }

    private fun pump() {
        if (currentId != null) return
        val id = queue.removeFirstOrNull() ?: return
        val spec = specs[id] ?: return
        currentId = id
        currentCancelNote = null
        conflictAll = null
        updateTask(id) { it.copy(status = TaskStatus.RUNNING, detail = "准备中…", progress = null) }
        persistActive()
        ensureService()
        notifyActiveThrottled(force = true)
        val scope = ScopeImpl(id)
        currentJob = mainScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { spec.run(scope) }
                completeCurrent(result, TaskStatus.DONE, result.message)
            } catch (c: TaskCancelledException) {
                completeCurrent(null, TaskStatus.CANCELLED, c.message ?: "操作已取消")
            } catch (c: CancellationException) {
                completeCurrent(null, TaskStatus.CANCELLED, currentCancelNote ?: "操作已取消")
            } catch (t: Throwable) {
                val reason = t.message ?: t.javaClass.simpleName
                val text = if (t is IOException || t is IllegalStateException || t is IllegalArgumentException) {
                    reason
                } else {
                    "操作失败：$reason"
                }
                completeCurrent(null, TaskStatus.FAILED, text)
            }
        }
    }

    private fun completeCurrent(result: TaskResult?, status: TaskStatus, message: String) {
        val id = currentId ?: return
        val task = find(id)
        currentId = null
        currentJob = null
        currentCancelNote = null
        conflictDeferred = null
        conflictAll = null
        specs.remove(id)
        cancelConflictNotification()
        updateTask(id) {
            it.copy(
                status = status,
                resultMessage = message,
                finishedAt = System.currentTimeMillis(),
                conflict = null,
                detail = null,
                progress = null,
            )
        }
        if (task != null) {
            notifyFinished(task, status, message)
            _events.tryEmit(
                TaskFinished(
                    taskId = id,
                    kind = task.kind,
                    status = status,
                    message = message,
                    undo = result?.undo,
                    clearClipboardId = result?.clearClipboardId,
                    clearSelectionPaneId = result?.clearSelectionPaneId,
                ),
            )
        }
        trimFinished()
        persistActive()
        pump()
        if (hasActive()) {
            notifyActiveThrottled(force = true)
        } else {
            stopService()
        }
    }

    private fun cancelInternal(taskId: Long, note: String? = null) {
        val task = find(taskId) ?: return
        if (task.status.isFinished) return
        if (taskId == currentId) {
            currentCancelNote = note
            currentJob?.cancel()
            return
        }
        queue.remove(taskId)
        specs.remove(taskId)
        val message = note ?: "已取消"
        updateTask(taskId) {
            it.copy(
                status = TaskStatus.CANCELLED,
                resultMessage = message,
                finishedAt = System.currentTimeMillis(),
                conflict = null,
                detail = null,
                progress = null,
            )
        }
        _events.tryEmit(TaskFinished(taskId, task.kind, TaskStatus.CANCELLED, message))
        persistActive()
        if (hasActive()) notifyActiveThrottled(force = true) else stopService()
    }

    private fun updateTask(id: Long, transform: (FileTask) -> FileTask): Boolean {
        var changed = false
        _tasks.update { list ->
            val index = list.indexOfFirst { it.id == id }
            if (index < 0) {
                list
            } else {
                val next = transform(list[index])
                if (next == list[index]) {
                    list
                } else {
                    changed = true
                    list.toMutableList().also { it[index] = next }
                }
            }
        }
        return changed
    }

    private fun find(id: Long): FileTask? = _tasks.value.firstOrNull { it.id == id }

    private fun queuedCount(): Int = _tasks.value.count { it.status == TaskStatus.QUEUED }

    private fun trimFinished() {
        _tasks.update { list ->
            val active = list.filter { it.status.isActive }
            val finished = list.filter { it.status.isFinished }
                .sortedByDescending { it.finishedAt ?: 0L }
                .take(MAX_FINISHED)
            (active + finished).sortedBy { it.id }
        }
    }

    // ───────────── 冲突等待 ─────────────

    private suspend fun askConflict(
        taskId: Long,
        entryName: String,
        existingIsDirectory: Boolean,
        index: Int,
        total: Int,
        move: Boolean,
    ): ConflictDecision? {
        conflictAll?.let { return it }
        val deferred = CompletableDeferred<ConflictDecision?>()
        withContext(Dispatchers.Main.immediate) {
            if (currentId != taskId) throw CancellationException("任务已结束")
            conflictDeferred = deferred
            val conflict = TaskConflict(entryName, move, index, total, existingIsDirectory)
            val changed = updateTask(taskId) {
                it.copy(status = TaskStatus.WAITING_CONFLICT, conflict = conflict, progress = null)
            }
            if (changed) {
                val task = find(taskId)
                if (task != null) showConflictNotification(task, conflict)
                notifyActiveThrottled(force = true)
            }
        }
        val decision = deferred.await()
        withContext(Dispatchers.Main.immediate) {
            if (currentId == taskId && find(taskId)?.status == TaskStatus.WAITING_CONFLICT) {
                conflictDeferred = null
                updateTask(taskId) { it.copy(status = TaskStatus.RUNNING, conflict = null) }
                cancelConflictNotification()
                notifyActiveThrottled(force = true)
            }
        }
        return decision
    }

    // ───────────── 进度回调 ─────────────

    private inner class ScopeImpl(private val taskId: Long) : TaskScope {
        override fun detail(detail: String) {
            mainScope.launch {
                val changed = updateTask(taskId) { task ->
                    if (task.status.isActive) task.copy(detail = detail) else task
                }
                if (changed) notifyActiveThrottled()
            }
        }

        override fun bytes(done: Long, total: Long?) {
            mainScope.launch {
                val detailText = if (total != null && total > 0) {
                    val pct = ((done.toDouble() / total) * 100).toInt().coerceIn(0, 100)
                    "${Formatter.formatShortFileSize(appContext, done)} / " +
                        "${Formatter.formatShortFileSize(appContext, total)} · $pct%"
                } else {
                    "已处理 ${Formatter.formatShortFileSize(appContext, done)}"
                }
                val fraction = if (total != null && total > 0) {
                    (done.toFloat() / total).coerceIn(0f, 1f)
                } else {
                    null
                }
                val changed = updateTask(taskId) { task ->
                    if (task.status.isActive) {
                        task.copy(detail = detailText, progress = fraction ?: task.progress)
                    } else {
                        task
                    }
                }
                if (changed) notifyActiveThrottled()
            }
        }

        override suspend fun conflict(
            entryName: String,
            existingIsDirectory: Boolean,
            index: Int,
            total: Int,
            move: Boolean,
        ): ConflictDecision? = askConflict(taskId, entryName, existingIsDirectory, index, total, move)
    }

    // ───────────── 服务与通知 ─────────────

    private fun ensureService() {
        if (serviceStarted) return
        serviceStarted = true
        runCatching {
            ContextCompat.startForegroundService(appContext, Intent(appContext, TaskService::class.java))
        }.onFailure { serviceStarted = false }
    }

    private fun stopService() {
        pendingNotify?.cancel()
        pendingNotify = null
        val nm = NotificationManagerCompat.from(appContext)
        runCatching { nm.cancel(TaskNotifications.ACTIVE_NOTIF_ID) }
        runCatching { nm.cancel(TaskNotifications.CONFLICT_NOTIF_ID) }
        runCatching { appContext.stopService(Intent(appContext, TaskService::class.java)) }
        serviceStarted = false
        persistActive()
    }

    private fun notifyActiveThrottled(force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (force || now - lastNotifyAt >= NOTIFY_INTERVAL_MS) {
            pendingNotify?.cancel()
            pendingNotify = null
            flushActiveNotification()
        } else if (pendingNotify == null) {
            pendingNotify = mainScope.launch {
                delay(NOTIFY_INTERVAL_MS)
                pendingNotify = null
                flushActiveNotification()
            }
        }
    }

    private fun flushActiveNotification() {
        lastNotifyAt = SystemClock.uptimeMillis()
        if (!serviceStarted) return
        val active = _tasks.value.firstOrNull { it.status.isActive } ?: return
        val notification = TaskNotifications.buildActive(appContext, active, queuedCount())
        runCatching {
            NotificationManagerCompat.from(appContext).notify(TaskNotifications.ACTIVE_NOTIF_ID, notification)
        }
    }

    private fun showConflictNotification(task: FileTask, conflict: TaskConflict) {
        runCatching {
            NotificationManagerCompat.from(appContext).notify(
                TaskNotifications.CONFLICT_NOTIF_ID,
                TaskNotifications.buildConflict(appContext, task, conflict),
            )
        }
    }

    private fun cancelConflictNotification() {
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(TaskNotifications.CONFLICT_NOTIF_ID)
        }
    }

    private fun notifyFinished(task: FileTask, status: TaskStatus, message: String) {
        runCatching {
            NotificationManagerCompat.from(appContext).notify(
                TaskNotifications.DONE_NOTIF_ID,
                TaskNotifications.buildFinished(appContext, task, status, message),
            )
        }
    }

    // ───────────── 中断记录 ─────────────

    private fun persistActive() {
        val active = _tasks.value.filter { it.status.isActive }
        if (active.isEmpty()) {
            prefs.edit().remove(KEY_ACTIVE).apply()
            return
        }
        val array = JSONArray()
        active.forEach { task ->
            array.put(
                JSONObject()
                    .put("id", task.id)
                    .put("kind", task.kind.name)
                    .put("title", task.title),
            )
        }
        prefs.edit().putString(KEY_ACTIVE, array.toString()).apply()
    }

    private fun recoverInterrupted() {
        val raw = prefs.getString(KEY_ACTIVE, null) ?: return
        prefs.edit().remove(KEY_ACTIVE).apply()
        val items = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val id = obj.optLong("id", 0L)
                val kind = runCatching { TaskKind.valueOf(obj.optString("kind")) }.getOrDefault(TaskKind.COPY)
                val title = obj.optString("title").ifBlank { "未完成的任务" }
                Triple(id, kind, title)
            }
        }.getOrDefault(emptyList())
        if (items.isEmpty()) return
        val now = System.currentTimeMillis()
        val recovered = items.map { (id, kind, title) ->
            FileTask(
                id = id,
                kind = kind,
                title = title,
                status = TaskStatus.INTERRUPTED,
                resultMessage = "应用在任务完成前被关闭",
                finishedAt = now,
            )
        }
        synchronized(idLock) {
            nextId = maxOf(nextId, recovered.maxOf { it.id } + 1)
        }
        _interruptedNotice.value = recovered.size
        _tasks.update { list ->
            val existing = list.map { it.id }.toSet()
            (list + recovered.filter { it.id !in existing }).sortedBy { it.id }
        }
    }

    companion object {
        private const val PREFS_NAME = "arke_tasks"
        private const val KEY_ACTIVE = "active"
        private const val NOTIFY_INTERVAL_MS = 400L
        private const val MAX_FINISHED = 40

        @Volatile
        private var instance: TaskManager? = null

        fun get(context: Context): TaskManager =
            instance ?: synchronized(this) {
                instance ?: TaskManager(context.applicationContext).also { instance = it }
            }
    }
}
