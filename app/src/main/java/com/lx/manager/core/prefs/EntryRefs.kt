package com.lx.manager.core.prefs

import android.content.Context
import com.lx.manager.core.storage.Entry
import com.lx.manager.core.storage.LocalNode
import com.lx.manager.core.storage.RemoteNode
import com.lx.manager.core.storage.SafNode
import com.lx.manager.core.storage.StorageNode
import org.json.JSONArray
import org.json.JSONObject

/**
 * 可持久化的文件 / 文件夹引用：收藏置顶与暂存架共用。
 * [key] 与 [StorageNode.key] 一致（列表里用来判断是否置顶）；其余字段用来在重启后重建节点。
 */
data class EntryRef(
    val key: String,
    val name: String,
    val isDirectory: Boolean,
    val kind: Kind,
    val path: String = "",
    val treeUri: String? = null,
    val segments: List<String> = emptyList(),
    /** 展示给用户的所在位置文字（可选，仅用于暂存架 / 置顶条副标题）。 */
    val location: String = "",
) {
    enum class Kind { LOCAL, SAF, REMOTE }

    companion object {
        fun from(entry: Entry): EntryRef? = fromNode(entry.node, entry.name)

        fun fromNode(node: StorageNode, name: String): EntryRef? = when (node) {
            is LocalNode -> EntryRef(
                key = node.key,
                name = name,
                isDirectory = node.isDirectory,
                kind = Kind.LOCAL,
                path = node.file.absolutePath,
                location = node.locationLabel,
            )

            is SafNode -> EntryRef(
                key = node.key,
                name = name,
                isDirectory = node.isDirectory,
                kind = Kind.SAF,
                treeUri = node.treeUri.toString(),
                segments = node.segments,
                location = node.locationLabel,
            )

            is RemoteNode -> EntryRef(
                key = node.key,
                name = name,
                isDirectory = node.isDirectory,
                kind = Kind.REMOTE,
                path = node.url,
                location = node.locationLabel,
            )
        }
    }
}

/** 置顶项排在最前，其余保持原有排序；没有置顶项时原样返回。 */
fun pinnedFirst(entries: List<Entry>, pinnedKeys: Set<String>): List<Entry> {
    if (pinnedKeys.isEmpty() || entries.size < 2) return entries
    val (pinned, rest) = entries.partition { it.node.key in pinnedKeys }
    return if (pinned.isEmpty()) entries else pinned + rest
}

internal fun EntryRef.toJson(): JSONObject = JSONObject().apply {
    put("key", key)
    put("name", name)
    put("dir", isDirectory)
    put("kind", kind.name)
    if (path.isNotEmpty()) put("path", path)
    treeUri?.let { put("tree", it) }
    if (segments.isNotEmpty()) {
        put("segments", JSONArray().apply { segments.forEach { put(it) } })
    }
    if (location.isNotEmpty()) put("location", location)
}

internal fun parseEntryRef(obj: JSONObject?): EntryRef? {
    if (obj == null) return null
    val key = obj.optString("key")
    val name = obj.optString("name")
    if (key.isEmpty() || name.isEmpty()) return null
    val kind = EntryRef.Kind.entries.firstOrNull { it.name == obj.optString("kind") } ?: return null
    val tree = obj.optString("tree").takeIf { it.isNotEmpty() }
    if (kind == EntryRef.Kind.SAF && tree == null) return null
    val path = obj.optString("path")
    if ((kind == EntryRef.Kind.LOCAL || kind == EntryRef.Kind.REMOTE) && path.isEmpty()) return null
    val segments = obj.optJSONArray("segments")?.let { arr ->
        buildList { for (i in 0 until arr.length()) add(arr.optString(i)) }
    } ?: emptyList()
    return EntryRef(
        key = key,
        name = name,
        isDirectory = obj.optBoolean("dir", false),
        kind = kind,
        path = path,
        treeUri = tree,
        segments = segments,
        location = obj.optString("location"),
    )
}

internal fun encodeEntryRefs(list: List<EntryRef>): String {
    val arr = JSONArray()
    list.forEach { arr.put(it.toJson()) }
    return arr.toString()
}

internal fun decodeEntryRefs(raw: String?): List<EntryRef> {
    if (raw.isNullOrEmpty()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                parseEntryRef(arr.optJSONObject(i))?.let { add(it) }
            }
        }.distinctBy { it.key }
    }.getOrDefault(emptyList())
}

/** 简单的条目引用列表存储（SharedPreferences + JSON 数组），置顶与暂存架各用一个实例。 */
class EntryRefListStore(context: Context, prefsName: String) {
    private val sp = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    @Volatile
    var items: List<EntryRef> = decodeEntryRefs(sp.getString(KEY_ITEMS, null))
        private set

    /** 返回新增的条数；已存在的 key 会被跳过，总数上限 [MAX_ITEMS]。 */
    @Synchronized
    fun addAll(refs: List<EntryRef>): Int {
        if (refs.isEmpty()) return 0
        val existing = items.mapTo(HashSet()) { it.key }
        val added = refs.asSequence()
            .filter { existing.add(it.key) }
            .distinctBy { it.key }
            .take((MAX_ITEMS - items.size).coerceAtLeast(0))
            .toList()
        if (added.isEmpty()) return 0
        items = (items + added).take(MAX_ITEMS)
        persist()
        return added.size
    }

    @Synchronized
    fun remove(key: String) {
        val next = items.filterNot { it.key == key }
        if (next.size == items.size) return
        items = next
        persist()
    }

    @Synchronized
    fun removeAll(keys: Set<String>) {
        if (keys.isEmpty()) return
        val next = items.filterNot { it.key in keys }
        if (next.size == items.size) return
        items = next
        persist()
    }

    @Synchronized
    fun clear() {
        if (items.isEmpty()) return
        items = emptyList()
        sp.edit().remove(KEY_ITEMS).apply()
    }

    private fun persist() {
        sp.edit().putString(KEY_ITEMS, encodeEntryRefs(items)).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
        const val MAX_ITEMS = 100
    }
}

/** 收藏置顶：可置顶文件或文件夹，列表中始终排在最前；「存储位置」首页也列出快捷入口。 */
class PinnedStore(context: Context) {
    private val store = EntryRefListStore(context, "arke_pinned")

    val pinned: List<EntryRef> get() = store.items

    fun addAll(refs: List<EntryRef>): Int = store.addAll(refs)

    fun remove(key: String) = store.remove(key)

    fun removeAll(keys: Set<String>) = store.removeAll(keys)
}

/** 暂存架：跨目录收集待处理的文件 / 文件夹，不移动原文件，可随时复制或移动到当前文件夹。 */
class ShelfStore(context: Context) {
    private val store = EntryRefListStore(context, "arke_shelf")

    val items: List<EntryRef> get() = store.items

    fun addAll(refs: List<EntryRef>): Int = store.addAll(refs)

    fun remove(key: String) = store.remove(key)

    fun clear() = store.clear()
}
