package com.arke.android.core.prefs

import com.arke.android.core.storage.*
import com.arke.android.core.files.*
import com.arke.android.core.media.*

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 保存下来的位置：本机目录用绝对路径，SAF 目录用授权树 URI + 分段路径。
 * `label` 是展示名称（通常就是文件夹名，卷根则如「内部存储」）。
 */
data class PlaceRef(
    val label: String,
    val path: String = "",
    val treeUri: String? = null,
    val segments: List<String> = emptyList(),
) {
    /** 判重用的稳定标识。 */
    val key: String
        get() = treeUri?.let { "saf:$it#${segments.joinToString("/")}" } ?: "local:$path"
}

/** 书签与最近访问的持久化存储（SharedPreferences `arke_places`）。 */
class PlacesStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("arke_places", Context.MODE_PRIVATE)

    @Volatile
    var bookmarks: List<PlaceRef> = emptyList()
        private set

    @Volatile
    var recents: List<PlaceRef> = emptyList()
        private set

    init {
        bookmarks = decode(sp.getString(KEY_BOOKMARKS, null))
        recents = decode(sp.getString(KEY_RECENTS, null))
    }

    /** 添加书签；已经存在时返回 false。 */
    @Synchronized
    fun addBookmark(ref: PlaceRef): Boolean {
        if (bookmarks.any { it.key == ref.key }) return false
        bookmarks = listOf(ref) + bookmarks
        sp.edit().putString(KEY_BOOKMARKS, encode(bookmarks)).apply()
        return true
    }

    @Synchronized
    fun removeBookmark(key: String) {
        val next = bookmarks.filterNot { it.key == key }
        if (next.size == bookmarks.size) return
        bookmarks = next
        sp.edit().putString(KEY_BOOKMARKS, encode(bookmarks)).apply()
    }

    /** 记录一次访问：同一位置去重后放到最前，只保留最近 [RECENT_LIMIT] 条。 */
    @Synchronized
    fun addRecent(ref: PlaceRef) {
        val existing = recents.firstOrNull()
        if (existing != null && existing.key == ref.key && existing.label == ref.label) return
        val next = (listOf(ref) + recents.filterNot { it.key == ref.key }).take(RECENT_LIMIT)
        recents = next
        sp.edit().putString(KEY_RECENTS, encode(recents)).apply()
    }

    @Synchronized
    fun clearRecents() {
        if (recents.isEmpty()) return
        recents = emptyList()
        sp.edit().remove(KEY_RECENTS).apply()
    }

    private fun encode(list: List<PlaceRef>): String {
        val arr = JSONArray()
        list.forEach { ref ->
            arr.put(
                JSONObject().apply {
                    put("label", ref.label)
                    put("path", ref.path)
                    ref.treeUri?.let { put("tree", it) }
                    if (ref.segments.isNotEmpty()) {
                        put("segments", JSONArray().apply { ref.segments.forEach { put(it) } })
                    }
                },
            )
        }
        return arr.toString()
    }

    private fun decode(raw: String?): List<PlaceRef> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val label = obj.optString("label")
                    val path = obj.optString("path")
                    val tree = obj.optString("tree").takeIf { it.isNotEmpty() }
                    val segments = obj.optJSONArray("segments")?.let { seg ->
                        buildList { for (j in 0 until seg.length()) add(seg.optString(j)) }
                    } ?: emptyList()
                    if (label.isBlank() && path.isBlank() && tree == null) continue
                    add(PlaceRef(label.ifBlank { path.ifBlank { "文件夹" } }, path, tree, segments))
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val KEY_BOOKMARKS = "bookmarks"
        const val KEY_RECENTS = "recents"
        const val RECENT_LIMIT = 30
    }
}
