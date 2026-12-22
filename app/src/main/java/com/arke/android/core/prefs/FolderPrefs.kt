package com.arke.android.core.prefs

import com.arke.android.core.files.SortColumn
import com.arke.android.core.files.SortOrder
import com.arke.android.core.remote.RemoteUrls
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.RemoteNode
import com.arke.android.core.storage.SafNode
import com.arke.android.core.storage.StorageNode

import android.content.Context
import org.json.JSONObject

/** 文件夹的浏览方式：列表、网格、照片（按月分组的原比例瀑布流）。 */
enum class ViewMode(val label: String) {
    LIST("列表"),
    GRID("网格"),
    PHOTO("照片"),
}

/** 一个文件夹记住的设置；null 表示没单独设过、沿用上级。 */
data class FolderPrefs(
    val viewMode: ViewMode? = null,
    val sortOrder: SortOrder? = null,
)

/**
 * 每个文件夹记住自己的视图与排序（对应原版 Arke 的「每个文件夹记住自己的视图、排序」）。
 * 没设过的文件夹沿上级目录继承，最后退回「存储位置」页的默认设置。
 * 存在 SharedPreferences 里，JSON 体积很小，读写都在内存 map 上完成。
 */
class FolderPrefsStore(context: Context) {

    private val prefs = context.getSharedPreferences("folder_prefs", Context.MODE_PRIVATE)
    private val map = mutableMapOf<String, FolderPrefs>()

    init {
        load()
    }

    /** 解析某个文件夹（或 [node] 为 null 时的默认页）应使用的设置，保证返回非空值。 */
    fun resolve(node: StorageNode?): FolderPrefs {
        if (node != null) {
            for (key in chainOf(node)) {
                map[key]?.let { return it }
            }
        }
        return map[DEFAULT_KEY] ?: FolderPrefs()
    }

    /** 保存某个文件夹的视图与排序；[node] 为 null 表示「存储位置」页的默认设置。 */
    fun saveFor(node: StorageNode?, viewMode: ViewMode, sortOrder: SortOrder) {
        val key = node?.let { keyOf(it) } ?: DEFAULT_KEY
        map[key] = FolderPrefs(viewMode, sortOrder)
        persist()
    }

    /** 默认设置（没有单独记住视图 / 排序的文件夹沿用它）。 */
    fun defaultPrefs(): FolderPrefs = map[DEFAULT_KEY] ?: FolderPrefs()

    /** 设置默认视图，保留默认排序；没有单独记录的文件夹刷新后即采用。 */
    fun saveDefaultView(mode: ViewMode) {
        val current = defaultPrefs()
        map[DEFAULT_KEY] = current.copy(viewMode = mode)
        persist()
    }

    /** 从当前节点一路向上到根（本机沿路径，SAF 沿授权树分段），返回可能命中的键。 */
    private fun chainOf(node: StorageNode): List<String> = when (node) {
        is LocalNode -> buildList {
            var dir = node.file
            while (true) {
                add(localKey(dir))
                dir = dir.parentFile ?: break
            }
        }

        is SafNode -> buildList {
            val tree = node.treeUri.toString()
            for (size in node.segments.size downTo 0) {
                add(safKey(tree, node.segments.take(size)))
            }
        }

        is RemoteNode -> buildList {
            var url: String? = node.url
            while (url != null) {
                add(remoteKey(url))
                url = RemoteUrls.parent(url)
            }
        }
    }

    private fun keyOf(node: StorageNode): String = when (node) {
        is LocalNode -> localKey(node.file)
        is SafNode -> safKey(node.treeUri.toString(), node.segments)
        is RemoteNode -> remoteKey(node.url)
    }

    private fun localKey(file: java.io.File): String = "local:${file.absolutePath}"

    private fun remoteKey(url: String): String = "remote:$url"

    private fun safKey(tree: String, segments: List<String>): String =
        "saf:$tree#${segments.joinToString("/")}"

    private fun load() {
        val raw = prefs.getString(KEY_MAP, null) ?: return
        runCatching {
            val root = JSONObject(raw)
            for (key in root.keys()) {
                val obj = root.optJSONObject(key) ?: continue
                val view = obj.optString("view").takeIf { it.isNotEmpty() }?.let { name ->
                    ViewMode.entries.firstOrNull { it.name == name }
                }
                val sort = obj.optJSONObject("sort")?.let { s ->
                    val column = SortColumn.entries.firstOrNull { it.name == s.optString("column") }
                        ?: SortColumn.NAME
                    SortOrder(
                        column = column,
                        ascending = s.optBoolean("ascending", true),
                        mixed = s.optBoolean("mixed", false),
                    )
                }
                map[key] = FolderPrefs(view, sort)
            }
        }.onFailure { map.clear() }
    }

    private fun persist() {
        runCatching {
            val root = JSONObject()
            map.forEach { (key, value) ->
                val obj = JSONObject()
                value.viewMode?.let { obj.put("view", it.name) }
                value.sortOrder?.let { sort ->
                    obj.put(
                        "sort",
                        JSONObject()
                            .put("column", sort.column.name)
                            .put("ascending", sort.ascending)
                            .put("mixed", sort.mixed),
                    )
                }
                root.put(key, obj)
            }
            prefs.edit().putString(KEY_MAP, root.toString()).apply()
        }
    }

    private companion object {
        const val KEY_MAP = "map"
        const val DEFAULT_KEY = "volumes"
    }
}
