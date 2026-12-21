package com.arke.android.core.storage

import com.arke.android.core.files.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 回收站里的一项。原位置信息足以把它放回原处（本机路径或 SAF 树 + 相对分段）。 */
data class TrashItem(
    val id: String,
    val name: String,
    val kind: String,
    val originalPath: String?,
    val treeUri: String?,
    val segments: List<String>,
    val deletedAt: Long,
    val isDirectory: Boolean,
    val sizeBytes: Long?,
) {
    val isSaf: Boolean get() = kind == KIND_SAF
    val originalLocation: String
        get() = if (isSaf) "SAF · ${treeUri.orEmpty()}" else originalPath.orEmpty()
    val key: String get() = "trash:$id"
}

/** 一次删除的结果：成功的回收站 id（可用来撤销）、成功数与失败项说明。 */
data class TrashMoveOutcome(
    val movedIds: List<String>,
    val moved: Int,
    val failed: List<String>,
)

/** 批量还原的结果。 */
data class TrashRestoreOutcome(
    val restored: Int,
    val failed: List<String>,
)

private const val KIND_LOCAL = "local"
private const val KIND_SAF = "saf"

/**
 * 自建回收站：Android 没有通用的系统回收站，删除时把文件移到应用专属目录
 * `Android/data/<包名>/files/ArkeTrash/<id>/data/<名字>`，同时写一份 `meta.json` 记录原位置。
 *
 * 同一存储卷上的本机文件直接 `renameTo` 秒移（不复制数据）；跨卷（如 SD 卡）或 SAF 文档
 * 才退回复制 + 删除源。还原同理：同卷直接移回，跨卷再复制。
 */
class TrashStore(private val context: Context) {

    /** 放在应用专属外部目录，不需要额外的存储权限。 */
    private val root: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "ArkeTrash")

    fun list(): List<TrashItem> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { readMeta(it) }
            .sortedByDescending { it.deletedAt }
    }

    /**
     * 把一批项移入回收站。逐项处理：单一项失败不会中断其余项，失败原因收集在结果里；
     * 只有整批被取消（协程取消）才抛 CancellationException。
     */
    suspend fun moveToTrash(
        entries: List<Entry>,
        onProgress: (String) -> Unit,
        onBytes: (done: Long, total: Long?) -> Unit = { _, _ -> },
    ): TrashMoveOutcome = withContext(Dispatchers.IO) {
        val movedIds = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for ((index, entry) in entries.withIndex()) {
            coroutineContext.ensureActive()
            onProgress("${index + 1}/${entries.size}：${entry.name}")
            val id = UUID.randomUUID().toString()
            val dir = File(root, id)
            val dataDir = File(dir, "data")
            try {
                val source = entry.node
                if (source is LocalNode) {
                    val srcPath = source.file.absolutePath
                    val rootPath = root.absolutePath
                    if (srcPath == rootPath || srcPath.startsWith("$rootPath/")) {
                        throw IOException("不能删除回收站里的内容")
                    }
                }
                if (!dataDir.mkdirs()) throw IOException("无法写入回收站")
                writeMeta(dir, entry, id)
                // 同卷本机文件：直接原子改名进回收站，大文件也是瞬间完成
                val renamed = (source as? LocalNode)?.let { local ->
                    local.exists() && local.file.renameTo(File(dataDir, entry.name))
                } == true
                if (!renamed) {
                    val total = if (entry.isDirectory) null else entry.sizeBytes
                    NodeIo.copyNode(source, LocalNode(dataDir), entry.name) { done ->
                        onBytes(done, total)
                    }
                    if (source.exists() && !source.delete()) throw IOException("无法删除：${entry.name}")
                }
                movedIds += id
            } catch (c: kotlinx.coroutines.CancellationException) {
                dir.deleteRecursively()
                throw c
            } catch (t: Throwable) {
                dir.deleteRecursively()
                val reason = t.message ?: t.javaClass.simpleName
                failed += "${entry.name}：$reason"
            }
        }
        TrashMoveOutcome(movedIds = movedIds, moved = movedIds.size, failed = failed)
    }

    /** 还原到原父目录；父目录已不存在或写入失败返回 false。 */
    suspend fun restore(item: TrashItem): Boolean = withContext(Dispatchers.IO) {
        restoreOne(item)
    }

    /** 按 id 批量还原（删除后的「撤销」用）。 */
    suspend fun restoreMany(ids: List<String>): TrashRestoreOutcome = withContext(Dispatchers.IO) {
        val wanted = ids.toSet()
        val items = list().filter { it.id in wanted }
        var restored = 0
        val failed = mutableListOf<String>()
        for (item in items) {
            coroutineContext.ensureActive()
            if (restoreOne(item)) {
                restored++
            } else {
                failed += item.name
            }
        }
        // id 存在但读不出 meta 的也算失败（给用户一个数量差）
        val missing = (ids.size - items.size).coerceAtLeast(0)
        if (missing > 0) failed += "$missing 项记录无法读取"
        TrashRestoreOutcome(restored = restored, failed = failed)
    }

    private suspend fun restoreOne(item: TrashItem): Boolean {
        val dir = File(root, item.id)
        val payload = File(dir, "data/${item.name}")
        if (!payload.exists()) return false
        val parent: StorageNode = if (item.isSaf) {
            val tree = Uri.parse(item.treeUri ?: return false)
            val parentSegments = item.segments.dropLast(1)
            val parentDoc = resolveSaf(context, tree, parentSegments) ?: return false
            if (!parentDoc.isDirectory) return false
            SafNode(context, parentDoc, tree, parentSegments)
        } else {
            val original = File(item.originalPath ?: return false)
            val parentDir = original.parentFile ?: return false
            if (!parentDir.exists() && !parentDir.mkdirs()) return false
            LocalNode(parentDir)
        }
        val targetName = NodeIo.uniqueName(parent, item.name)
        // 同卷本机：直接改名放回原位（秒还原）；否则复制回去
        if (parent is LocalNode && payload.renameTo(File(parent.file, targetName))) {
            dir.deleteRecursively()
            return true
        }
        NodeIo.copyNode(LocalNode(payload), parent, targetName)
        dir.deleteRecursively()
        return true
    }

    /** 永久删除回收站里的一项。 */
    fun deleteForever(id: String) {
        File(root, id).deleteRecursively()
    }

    /** 清空回收站。 */
    fun clear() {
        root.listFiles().orEmpty().forEach { it.deleteRecursively() }
    }

    private fun writeMeta(dir: File, entry: Entry, id: String) {
        val node = entry.node
        val meta = JSONObject().apply {
            put("id", id)
            put("name", entry.name)
            put("deletedAt", System.currentTimeMillis())
            put("isDirectory", entry.isDirectory)
            put("sizeBytes", entry.sizeBytes ?: JSONObject.NULL)
            when (node) {
                is LocalNode -> {
                    put("kind", KIND_LOCAL)
                    put("path", node.file.absolutePath)
                }

                is SafNode -> {
                    put("kind", KIND_SAF)
                    put("treeUri", node.treeUri.toString())
                    put("segments", JSONArray(node.segments))
                }
            }
        }
        File(dir, "meta.json").writeText(meta.toString())
    }

    private fun readMeta(dir: File): TrashItem? = runCatching {
        val meta = JSONObject(File(dir, "meta.json").readText())
        val kind = meta.optString("kind", KIND_LOCAL)
        val segmentsJson = meta.optJSONArray("segments")
        val segments = buildList {
            if (segmentsJson != null) {
                for (i in 0 until segmentsJson.length()) add(segmentsJson.getString(i))
            }
        }
        TrashItem(
            id = meta.getString("id"),
            name = meta.getString("name"),
            kind = kind,
            originalPath = if (meta.has("path") && !meta.isNull("path")) meta.getString("path") else null,
            treeUri = if (meta.has("treeUri") && !meta.isNull("treeUri")) meta.getString("treeUri") else null,
            segments = segments,
            deletedAt = meta.optLong("deletedAt"),
            isDirectory = meta.optBoolean("isDirectory"),
            sizeBytes = if (meta.has("sizeBytes") && !meta.isNull("sizeBytes")) meta.getLong("sizeBytes") else null,
        )
    }.getOrNull()
}
