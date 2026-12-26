package com.lx.manager.core.storage

/**
 * 目录里的一项。`node` 是底层存储节点；名称、大小、时间都是从节点读出来的快照，
 * 方便列表渲染时不用再做 IO。
 */
data class Entry(
    val node: StorageNode,
    val name: String = node.name,
    val isDirectory: Boolean = node.isDirectory,
    val sizeBytes: Long? = node.sizeBytes,
    val modifiedAt: Long? = node.modifiedAt,
    /** 覆盖默认的“大小 · 日期”副标题，目前用于存储卷（可用空间）。 */
    val subtitle: String? = null,
    /** 进入该项需要「所有文件访问」权限。 */
    val requiresAllFilesAccess: Boolean = false,
    /** 不是真实文件/文件夹、点击后触发界面动作的特殊项（例如「添加网络位置」）。 */
    val action: EntryAction? = null,
)

/** 存储位置页里的特殊动作项。 */
enum class EntryAction {
    ADD_REMOTE,
}

/** 当前浏览位置。Android 没有盘符：虚拟的存储位置页 + 统一的目录节点（本机或 SAF）。 */
sealed interface Place {
    val displayName: String
    val pathLabel: String

    /** 虚拟根页面：列出本机全部存储卷与应用专属目录。 */
    data object Volumes : Place {
        override val displayName: String get() = "存储位置"
        override val pathLabel: String get() = "选择要浏览的存储位置"
    }

    data class Folder(val node: StorageNode, val title: String? = null) : Place {
        override val displayName: String get() = title ?: node.name.ifEmpty { "AAA奶蛙管理器" }
        override val pathLabel: String get() = node.locationLabel
    }
}

/** 粘贴遇到同名项时的选择；null（不返回选择）表示取消剩余操作。 */
enum class ConflictDecision { OVERWRITE, KEEP_BOTH, SKIP }

/** 粘贴/移动成功创建的一项：`original` 是来源项，`node` 是目标位置的实际节点（用来撤销）。 */
data class PasteCreated(val original: Entry, val node: StorageNode, val name: String)

/** 一次粘贴的结果：成功创建的项、跳过的数量、失败说明，以及是否被用户中途取消。 */
data class PasteOutcome(
    val created: List<PasteCreated>,
    val skipped: Int,
    val failures: List<String>,
    val cancelled: Boolean = false,
)

/** 批量重命名的结果。 */
data class BatchOutcome(val renamed: Int, val failed: List<String>)

/** 撤销粘贴/移动的结果。 */
data class UndoOutcome(val reverted: Int, val failed: List<String>)
