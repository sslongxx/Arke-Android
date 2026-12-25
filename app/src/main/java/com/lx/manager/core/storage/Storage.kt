package com.lx.manager.core.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import androidx.documentfile.provider.DocumentFile
import com.lx.manager.core.files.RenamePreview
import com.lx.manager.core.files.SortOrder
import com.lx.manager.core.files.sortEntries
import com.lx.manager.core.prefs.EntryRef
import com.lx.manager.core.prefs.PlaceRef
import com.lx.manager.core.remote.RemoteClient
import com.lx.manager.core.remote.RemoteStore
import com.lx.manager.core.remote.RemoteUrls
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 「存储位置」页里「添加网络位置」入口的占位节点 key（点击时按 [Entry.action] 处理，不访问网络）。 */
private const val ADD_REMOTE_KEY = "remote:add"

/**
 * 存储仓库：列目录、进入目录、展示存储卷，以及文件操作（新建/重命名/移入回收站/复制/移动）。
 * 所有阻塞操作都切到 `Dispatchers.IO`；界面层只需要调用这些挂起函数。
 */
class StorageRepository(private val context: Context) {

    private val trash = TrashStore(context)

    /** 网络位置连接的持久化（与界面共用同一个实例，保证缓存一致）。 */
    val remoteStore = RemoteStore(context)

    /** 应用专属目录（不需要任何存储权限），同时存放首次启动的示例文件。 */
    fun appHome(): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "LX").apply { mkdirs() }

    fun list(place: Place, showHidden: Boolean, order: SortOrder): List<Entry> = when (place) {
        is Place.Volumes -> volumes()
        is Place.Folder -> sortEntries(place.node.list(showHidden).map { Entry(it) }, order)
    }

    fun enter(place: Place, entry: Entry): Place.Folder? {
        if (!entry.isDirectory) return null
        return when (place) {
            is Place.Volumes -> Place.Folder(entry.node, title = entry.name)
            is Place.Folder -> Place.Folder(entry.node)
        }
    }

    fun readBytes(entry: Entry): ByteArray =
        entry.node.openInput()?.use { it.readBytes() } ?: error("无法打开文件")

    fun openTree(uri: Uri): Place.Folder? {
        val doc = DocumentFile.fromTreeUri(context, uri) ?: return null
        if (!doc.isDirectory) return null
        return Place.Folder(SafNode(context, doc, uri, emptyList()), title = doc.name ?: "已选文件夹")
    }

    /** 新建文件夹；返回创建好的节点（同名时自动加序号）。 */
    suspend fun createFolder(place: Place.Folder, rawName: String): StorageNode = withContext(Dispatchers.IO) {
        val name = rawName.trim()
        NodeIo.validateFileName(name)?.let { throw IllegalArgumentException(it) }
        val finalName = NodeIo.uniqueName(place.node, name)
        place.node.createDirectory(finalName)
    }

    /** 重命名；返回改名后的节点（撤销时要用），同名冲突或失败时抛出。 */
    suspend fun rename(entry: Entry, rawName: String): StorageNode = withContext(Dispatchers.IO) {
        renameNode(entry.node, rawName)
    }

    /** 把某个节点改成新名字；同名冲突或失败时抛出。 */
    suspend fun renameNode(node: StorageNode, rawName: String): StorageNode = withContext(Dispatchers.IO) {
        val name = rawName.trim()
        NodeIo.validateFileName(name)?.let { throw IllegalArgumentException(it) }
        if (name == node.name) return@withContext node
        val parent = node.parent() ?: throw IllegalStateException("无法找到上级目录")
        if (parent.child(name) != null) throw IllegalStateException("已存在同名项目：$name")
        node.rename(name) ?: throw IllegalStateException("重命名失败：$name")
    }

    suspend fun moveToTrash(
        entries: List<Entry>,
        onProgress: (String) -> Unit,
        onBytes: (done: Long, total: Long?) -> Unit = { _, _ -> },
    ): TrashMoveOutcome = withContext(Dispatchers.IO) { trash.moveToTrash(entries, onProgress, onBytes) }

    suspend fun listTrash(): List<TrashItem> = withContext(Dispatchers.IO) { trash.list() }

    suspend fun restoreTrash(item: TrashItem): Boolean = withContext(Dispatchers.IO) { trash.restore(item) }

    suspend fun restoreTrashMany(ids: List<String>): TrashRestoreOutcome =
        withContext(Dispatchers.IO) { trash.restoreMany(ids) }

    suspend fun deleteTrashForever(id: String) = withContext(Dispatchers.IO) { trash.deleteForever(id) }

    suspend fun clearTrash() = withContext(Dispatchers.IO) { trash.clear() }

    /**
     * 把一批项复制或移动到目标目录。
     * 同名项通过 [onConflict] 询问用户（覆盖 / 保留两者 / 跳过）；返回 null 表示取消剩余项。
     * 移动本机→本机且同卷时直接改名（瞬间完成），跨卷或 SAF 才复制后删除源。
     * 单项失败不会中断其余项，失败原因收集在 [PasteOutcome.failures]。
     */
    suspend fun paste(
        entries: List<Entry>,
        dest: StorageNode,
        move: Boolean,
        onProgress: (String) -> Unit = {},
        onBytes: (done: Long, total: Long?) -> Unit = { _, _ -> },
        onConflict: suspend (entry: Entry, existing: StorageNode, index: Int, total: Int) -> ConflictDecision? =
            { _, _, _, _ -> ConflictDecision.KEEP_BOTH },
    ): PasteOutcome = withContext(Dispatchers.IO) {
        val created = mutableListOf<PasteCreated>()
        val failures = mutableListOf<String>()
        var skipped = 0
        var cancelled = false
        for ((index, entry) in entries.withIndex()) {
            coroutineContext.ensureActive()
            onProgress("${index + 1}/${entries.size}：${entry.name}")
            try {
                if (entry.node.key == dest.key) {
                    skipped++
                    continue
                }
                val sameParent = entry.node.parent()?.key == dest.key
                if (sameParent && move) {
                    // 移动到本来就在的目录：无事可做
                    skipped++
                    continue
                }
                if (entry.isDirectory && isInside(entry.node, dest)) {
                    throw IOException("不能把文件夹「${entry.name}」放到它自己里面")
                }
                var targetName = entry.name
                val existing = dest.child(entry.name)
                if (existing != null) {
                    val decision: ConflictDecision? = if (sameParent && !move) {
                        // 在同一目录里复制：直接保留两者（加序号），不必打扰用户
                        ConflictDecision.KEEP_BOTH
                    } else {
                        onConflict(entry, existing, index + 1, entries.size)
                    }
                    if (decision == null) {
                        cancelled = true
                        break
                    }
                    when (decision) {
                        ConflictDecision.SKIP -> {
                            skipped++
                            continue
                        }

                        ConflictDecision.KEEP_BOTH -> {
                            targetName = NodeIo.uniqueName(dest, entry.name)
                        }

                        ConflictDecision.OVERWRITE -> {
                            if (!existing.delete()) throw IOException("无法覆盖已有项目：${entry.name}")
                            targetName = entry.name
                        }
                    }
                }
                val byteTotal = if (entry.isDirectory) null else entry.sizeBytes
                val onCopyBytes: (Long) -> Unit = { done -> onBytes(done, byteTotal) }
                val node = if (move) {
                    moveNode(entry.node, dest, targetName, onCopyBytes)
                } else {
                    NodeIo.copyNode(entry.node, dest, targetName, onBytes = onCopyBytes)
                    dest.child(targetName) ?: throw IOException("无法确认复制结果：$targetName")
                }
                created += PasteCreated(entry, node, node.name)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                val reason = t.message ?: t.javaClass.simpleName
                failures += "${entry.name}：$reason"
            }
        }
        PasteOutcome(created = created, skipped = skipped, failures = failures, cancelled = cancelled)
    }

    /** 撤销一次粘贴/移动：复制出来的删掉，移动过去的搬回原目录。 */
    suspend fun undoPaste(
        created: List<PasteCreated>,
        move: Boolean,
        onProgress: (String) -> Unit = {},
        onBytes: (done: Long, total: Long?) -> Unit = { _, _ -> },
    ): UndoOutcome = withContext(Dispatchers.IO) {
        var reverted = 0
        val failures = mutableListOf<String>()
        for (item in created) {
            coroutineContext.ensureActive()
            onProgress(item.name)
            try {
                if (!item.node.exists()) continue
                if (move) {
                    val parent = item.original.node.parent() ?: throw IOException("找不到原目录")
                    if (parent is LocalNode && !parent.exists() && !parent.file.mkdirs()) {
                        throw IOException("原目录已不存在")
                    }
                    val targetName = if (parent.child(item.original.name) == null) {
                        item.original.name
                    } else {
                        NodeIo.uniqueName(parent, item.original.name)
                    }
                    val byteTotal = if (item.node.isDirectory) null else item.node.sizeBytes
                    moveNode(item.node, parent, targetName) { done -> onBytes(done, byteTotal) }
                } else {
                    if (!item.node.delete()) throw IOException("无法删除")
                }
                reverted++
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failures += "${item.original.name}：${t.message ?: t.javaClass.simpleName}"
            }
        }
        UndoOutcome(reverted = reverted, failed = failures)
    }

    /** 批量重命名：先把所有要改的项改成临时名，再改成目标名，避免链式/互换冲突。 */
    suspend fun batchRename(plan: List<RenamePreview>): BatchOutcome = withContext(Dispatchers.IO) {
        val targets = plan.filter { it.changed && it.newName != it.entry.name }
        if (targets.isEmpty()) return@withContext BatchOutcome(0, emptyList())
        val failures = mutableListOf<String>()
        val temped = mutableListOf<Pair<RenamePreview, StorageNode>>()
        for (item in targets) {
            coroutineContext.ensureActive()
            val tempName = ".arke_tmp_${UUID.randomUUID()}"
            val renamed = item.entry.node.rename(tempName)
            if (renamed == null) {
                failures += "${item.entry.name}：无法重命名"
            } else {
                temped += item to renamed
            }
        }
        if (failures.isNotEmpty()) {
            // 第一阶段有失败：把已经改成临时名的全部还原，整批保持原样
            temped.forEach { (item, node) -> node.rename(item.entry.name) }
            return@withContext BatchOutcome(0, failures)
        }
        var renamedCount = 0
        for ((item, node) in temped) {
            val finalNode = node.rename(item.newName)
            if (finalNode == null) {
                node.rename(item.entry.name)
                failures += "${item.entry.name}：无法改为「${item.newName}」"
            } else {
                renamedCount++
            }
        }
        BatchOutcome(renamed = renamedCount, failed = failures)
    }

    /** 删除刚新建的空文件夹（撤销新建）；里面有东西时返回 false，不误删。 */
    suspend fun deleteIfEmpty(node: StorageNode): Boolean = withContext(Dispatchers.IO) {
        when (node) {
            is LocalNode -> node.file.isDirectory && node.file.list()?.isEmpty() == true && node.file.delete()
            is SafNode -> node.doc.isDirectory && node.doc.listFiles().isEmpty() && node.doc.delete()
            is RemoteNode -> node.isDirectory && node.list(showHidden = true).isEmpty() &&
                runCatching { node.delete() }.getOrDefault(false)
        }
    }

    /** 移动一个节点（本机→本机先试改名，失败或跨卷/SAF 走复制后删除源）。 */
    private suspend fun moveNode(
        source: StorageNode,
        dest: StorageNode,
        targetName: String,
        onBytes: ((Long) -> Unit)? = null,
    ): StorageNode {
        if (source is LocalNode && dest is LocalNode) {
            val target = File(dest.file, targetName)
            if (source.file.renameTo(target)) return LocalNode(target)
        }
        // 同一台服务器上移动：直接改名，不必先下载再上传
        if (source is RemoteNode && dest is RemoteNode &&
            RemoteUrls.origin(source.url) == RemoteUrls.origin(dest.url)
        ) {
            val targetUrl = RemoteUrls.join(dest.url, targetName)
            RemoteClient.rename(source.url, targetUrl)
            return RemoteNode.fromUrl(
                url = targetUrl,
                name = targetName,
                isDirectory = source.isDirectory,
                sizeBytes = source.sizeBytes,
                modifiedAt = source.modifiedAt,
            )
        }
        NodeIo.copyNode(source, dest, targetName, onBytes = onBytes)
        val created = dest.child(targetName) ?: throw IOException("无法确认移动结果：$targetName")
        if (source.exists() && !source.delete()) throw IOException("已复制但无法删除原项目：${source.name}")
        return created
    }

    /** 目标目录是否就在源文件夹里面（防止把文件夹复制/移动进它自己）。 */
    private fun isInside(source: StorageNode, dest: StorageNode): Boolean = when {
        source is LocalNode && dest is LocalNode -> {
            val src = source.file.absolutePath
            val dst = dest.file.absolutePath
            dst == src || dst.startsWith(src + File.separator)
        }

        source is SafNode && dest is SafNode -> source.treeUri == dest.treeUri &&
            dest.segments.size > source.segments.size &&
            dest.segments.take(source.segments.size) == source.segments

        source is RemoteNode && dest is RemoteNode -> {
            val src = source.url.trimEnd('/')
            val dst = dest.url.trimEnd('/')
            dst == src || dst.startsWith("$src/")
        }

        else -> false
    }

    /** 存储位置页：内部存储共享目录、可移除存储卷、应用专属目录。 */
    private fun volumes(): List<Entry> {
        val out = mutableListOf<Entry>()

        val primary = primaryStorage()
        out += Entry(
            node = LocalNode(primary),
            name = "内部存储",
            subtitle = volumeSubtitle(primary, removable = false),
            requiresAllFilesAccess = true,
        )

        removableVolumes().forEach { (label, dir) ->
            out += Entry(
                node = LocalNode(dir),
                name = label,
                subtitle = volumeSubtitle(dir, removable = true),
                requiresAllFilesAccess = true,
            )
        }

        out += Entry(
            node = LocalNode(appHome()),
            name = "应用专属目录",
            subtitle = "无需权限 · 存放示例文件",
        )

        // 已保存的网络位置（SFTP / WebDAV / FTP）：点击直接进入，连接在「设置 → 工具 → 网络位置」管理
        remoteStore.connections().forEach { conn ->
            out += Entry(
                node = RemoteNode.fromUrl(conn.rootUrl, name = conn.label, isDirectory = true),
                name = conn.label,
                subtitle = conn.subtitle,
                isDirectory = true,
            )
        }
        out += Entry(
            node = RemoteNode(url = ADD_REMOTE_KEY, name = "添加网络位置", isDirectory = true),
            name = "添加网络位置",
            subtitle = "SFTP · WebDAV · FTP",
            isDirectory = true,
            action = EntryAction.ADD_REMOTE,
        )
        return out
    }

    /**
     * 全盘索引覆盖的本地根目录（标签 + 目录）。授权后是内部存储与可移除卷；
     * 未授权时只有不需要权限的应用专属目录。SAF 目录没有真实路径，不在这里。
     */
    fun indexVolumes(permissionGranted: Boolean): List<Pair<String, File>> {
        if (!permissionGranted) return listOf("应用专属目录" to appHome())
        val out = mutableListOf<Pair<String, File>>()
        out += "内部存储" to primaryStorage()
        out += removableVolumes()
        return out
    }

    /** 把绝对路径换成界面上的位置文字（如「内部存储/DCIM」）。 */
    fun displayLocation(absolutePath: String): String = displayLocation(absolutePath, roots())

    /** 该位置是否位于需要「所有文件访问」权限的本机卷上（应用专属目录与 SAF 目录不需要）。 */
    fun needsAllFilesAccess(place: Place?): Boolean = when (place) {
        is Place.Folder -> needsAllFilesAccess(place.node)
        else -> false
    }

    /** 该节点是否位于需要「所有文件访问」权限的本机卷上。 */
    fun needsAllFilesAccess(node: StorageNode): Boolean {
        val file = (node as? LocalNode)?.file ?: return false
        return !isPathUnder(file.absolutePath, appHome().absolutePath)
    }

    /**
     * 把收藏置顶 / 暂存架里的引用还原成可用的条目；原项已删除或权限失效时返回 null。
     * 网络位置不额外请求网络，直接按 URL 构造节点。
     */
    fun resolveEntryRef(ref: EntryRef): Entry? {
        return when (ref.kind) {
            EntryRef.Kind.LOCAL -> {
                val file = File(ref.path)
                if (!file.exists()) return null
                val node = LocalNode(file)
                Entry(node, requiresAllFilesAccess = needsAllFilesAccess(node))
            }

            EntryRef.Kind.SAF -> {
                val tree = ref.treeUri?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
                val doc = resolveSaf(context, tree, ref.segments)?.takeIf { it.exists() } ?: return null
                Entry(SafNode(context, doc, tree, ref.segments))
            }

            EntryRef.Kind.REMOTE -> {
                if (ref.path.isEmpty()) return null
                Entry(RemoteNode.fromUrl(ref.path, name = ref.name, isDirectory = ref.isDirectory))
            }
        }
    }

    /** 把当前文件夹保存成可持久化的位置引用（书签 / 最近）。 */
    fun refOf(place: Place.Folder): PlaceRef = when (val node = place.node) {
        is LocalNode -> PlaceRef(label = place.displayName, path = node.file.absolutePath)
        is SafNode -> PlaceRef(
            label = place.displayName,
            path = "",
            treeUri = node.treeUri.toString(),
            segments = node.segments,
        )

        is RemoteNode -> PlaceRef(label = place.displayName, path = node.url)
    }

    /** 把保存的位置引用还原成可浏览的目录；目录已删除或授权失效时返回 null。 */
    fun resolveRef(ref: PlaceRef): Place.Folder? {
        val tree = ref.treeUri
        if (tree != null) {
            val uri = runCatching { Uri.parse(tree) }.getOrNull() ?: return null
            val doc = resolveSaf(context, uri, ref.segments) ?: return null
            if (!doc.isDirectory) return null
            val node = SafNode(context, doc, uri, ref.segments)
            val title = ref.label.takeIf { it.isNotBlank() && it != doc.name }
            return Place.Folder(node, title = title)
        }
        if (RemoteUrls.isRemoteUrl(ref.path)) {
            val parsed = RemoteUrls.parse(ref.path) ?: return null
            val url = RemoteUrls.build(parsed.scheme, parsed.user, parsed.host, parsed.port, parsed.path)
            val label = ref.label.takeIf { it.isNotBlank() }
            val node = RemoteNode.fromUrl(url, name = label ?: RemoteUrls.name(url), isDirectory = true)
            return Place.Folder(node)
        }
        val file = File(ref.path)
        if (!file.isDirectory) return null
        val title = ref.label.takeIf { it.isNotBlank() && it != file.name }
        return Place.Folder(LocalNode(file), title = title)
    }

    /**
     * 从卷根到目标文件夹的完整位置链，跳转后按返回键可以自然逐级向上。
     * 不在已知卷内的路径（极少见）只返回自身。
     */
    fun chainTo(place: Place.Folder): List<Place.Folder> = when (val node = place.node) {
        is LocalNode -> chainToLocal(place, roots()) ?: listOf(place)

        is SafNode -> {
            val tree = node.treeUri
            val rootDoc = DocumentFile.fromTreeUri(context, tree)
            if (rootDoc == null) {
                listOf(place)
            } else {
                val out = mutableListOf<Place.Folder>()
                val rootTitle = if (node.segments.isEmpty()) place.displayName else rootDoc.name ?: "已选文件夹"
                out += Place.Folder(SafNode(context, rootDoc, tree, emptyList()), title = rootTitle)
                for (size in 1..node.segments.size) {
                    val segs = node.segments.take(size)
                    val doc = resolveSaf(context, tree, segs) ?: break
                    if (!doc.isDirectory) break
                    out += Place.Folder(SafNode(context, doc, tree, segs))
                }
                if (out.isEmpty()) {
                    listOf(place)
                } else {
                    val last = out.last()
                    val explicitTitle = place.title
                    if (last.node.key == node.key && explicitTitle != null && explicitTitle != last.displayName) {
                        out[out.size - 1] = Place.Folder(node, title = explicitTitle)
                    }
                    out
                }
            }
        }

        is RemoteNode -> {
            val chain = ArrayDeque<String>()
            var cursor: String? = node.url
            while (cursor != null) {
                chain.addFirst(cursor)
                cursor = RemoteUrls.parent(cursor)
            }
            chain.mapIndexed { index, url ->
                if (url == node.url) {
                    place
                } else if (index == 0) {
                    val label = remoteStore.findByOrigin(RemoteUrls.origin(url))?.label
                        ?: RemoteUrls.name(url)
                    Place.Folder(RemoteNode.fromUrl(url, name = label, isDirectory = true))
                } else {
                    Place.Folder(RemoteNode.fromUrl(url, isDirectory = true))
                }
            }
        }
    }

    /**
     * 解析「跳转路径」输入：
     *  - 绝对路径：/storage/emulated/0/DCIM
     *  - 卷名路径：内部存储/DCIM、<SD 卡名>/Download、应用专属目录/LX
     *  - 相对路径：../Download、子文件夹名（相对当前栏所在文件夹，支持 .. 与本机路径）
     */
    fun resolvePathInput(raw: String, relativeTo: Place.Folder?): Place.Folder? {
        val text = raw.trim()
        // 远程地址（sftp://…、https://…、http://…、ftp://…）直接按 URL 打开
        if (RemoteUrls.isRemoteUrl(text)) {
            val parsed = RemoteUrls.parse(text) ?: return null
            val url = RemoteUrls.build(parsed.scheme, parsed.user, parsed.host, parsed.port, parsed.path)
            return Place.Folder(RemoteNode.fromUrl(url, isDirectory = true))
        }
        val base = (relativeTo?.node as? LocalNode)?.file
        val file = resolveLocalPathInput(text, roots(), base) ?: return null
        return Place.Folder(LocalNode(file))
    }

    private fun roots(): List<VolumeRoot> =
        localVolumeRoots(primaryStorage(), removableVolumes(), appHome())

    private fun primaryStorage(): File =
        @Suppress("DEPRECATION") Environment.getExternalStorageDirectory()

    private fun removableVolumes(): List<Pair<String, File>> =
        StorageVolumes.mounted(context).map { it.label to File(it.path) }

    private fun volumeSubtitle(dir: File, removable: Boolean): String {
        val stat = runCatching { StatFs(dir.absolutePath) }.getOrNull()
            ?: return if (removable) "可移除存储" else "内部存储"
        val available = Formatter.formatShortFileSize(context, stat.availableBytes)
        val total = Formatter.formatShortFileSize(context, stat.totalBytes)
        val prefix = if (removable) "可移除 · " else ""
        return "${prefix}可用 $available / 共 $total"
    }
}
