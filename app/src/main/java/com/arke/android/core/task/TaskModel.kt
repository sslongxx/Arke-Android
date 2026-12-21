package com.arke.android.core.task

import com.arke.android.core.storage.ConflictDecision
import com.arke.android.core.storage.PasteCreated
import com.arke.android.core.storage.StorageNode
import java.util.concurrent.CancellationException

/** 可进入任务中心的后台文件操作类型。 */
enum class TaskKind(val label: String) {
    COPY("复制"),
    MOVE("移动"),
    TRASH("移到回收站"),
    DELETE("永久删除"),
    COMPRESS("压缩"),
    EXTRACT("解压"),
    RECEIVE("接收"),
}

enum class TaskStatus {
    QUEUED,
    RUNNING,
    WAITING_CONFLICT,
    DONE,
    FAILED,
    CANCELLED,
    /** 进程结束时任务还没有跑完，下次启动时留下的记录。 */
    INTERRUPTED;

    val isActive: Boolean get() = this == QUEUED || this == RUNNING || this == WAITING_CONFLICT
    val isFinished: Boolean get() = !isActive
}

/** 等待用户决定的同名冲突。 */
data class TaskConflict(
    val entryName: String,
    val move: Boolean,
    val index: Int,
    val total: Int,
    val existingIsDirectory: Boolean,
)

/** 任务中心展示的一条任务。 */
data class FileTask(
    val id: Long,
    val kind: TaskKind,
    val title: String,
    val status: TaskStatus = TaskStatus.QUEUED,
    val detail: String? = null,
    val progress: Float? = null,
    val conflict: TaskConflict? = null,
    val resultMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
)

/** 最近一次可撤销的操作。 */
sealed interface UndoOp {
    data class Trash(val ids: List<String>) : UndoOp
    data class Rename(val nodeAfter: StorageNode, val oldName: String) : UndoOp
    data class CreateFolder(val node: StorageNode) : UndoOp
    data class Paste(val created: List<PasteCreated>, val move: Boolean) : UndoOp
    data class Zip(val node: StorageNode) : UndoOp
}

/** 任务完成时交回给界面的结果：提示文案、撤销凭据与需要清理的界面状态。 */
data class TaskResult(
    val message: String,
    val undo: UndoOp? = null,
    val clearClipboardId: Long? = null,
    val clearSelectionPaneId: Int? = null,
)

/** 任务执行体可以调用的进度/冲突汇报接口。 */
interface TaskScope {
    /** 阶段进度文字（如“3/10：名字”）。 */
    fun detail(detail: String)

    /** 字节进度；[total] 为空时只显示已处理量。 */
    fun bytes(done: Long, total: Long?)

    /** 遇到同名冲突：挂起任务并通知界面/通知栏，等待用户回答；返回 null 表示取消剩余项。 */
    suspend fun conflict(
        entryName: String,
        existingIsDirectory: Boolean,
        index: Int,
        total: Int,
        move: Boolean,
    ): ConflictDecision?
}

/** 描述一个待执行的任务；[run] 在后台线程执行，进度与冲突通过 [TaskScope] 汇报。 */
data class TaskSpec(
    val kind: TaskKind,
    val title: String,
    val run: suspend (TaskScope) -> TaskResult,
)

/** 任务结束时发给界面的通知（由 TaskManager 在主线程发出）。 */
data class TaskFinished(
    val taskId: Long,
    val kind: TaskKind,
    val status: TaskStatus,
    val message: String,
    val undo: UndoOp? = null,
    val clearClipboardId: Long? = null,
    val clearSelectionPaneId: Int? = null,
)

/** 任务被用户取消，但执行体还想带一句说明（例如解压取消后保留了多少文件）。 */
class TaskCancelledException(message: String? = null) : CancellationException(message)
