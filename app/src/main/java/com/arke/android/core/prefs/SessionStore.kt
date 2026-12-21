package com.arke.android.core.prefs

import com.arke.android.core.storage.*
import com.arke.android.core.files.*
import com.arke.android.core.media.*

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 会话里保存的一个位置：虚拟的「存储位置」页，或一个文件夹引用。 */
sealed interface SavedPlace {
    data object Volumes : SavedPlace
    data class Folder(val ref: PlaceRef) : SavedPlace
}

/** 一个浏览栏要恢复的内容：位置栈与选中项（节点 key，恢复后按当前目录里实际存在的项过滤）。 */
data class SavedPane(
    val stack: List<SavedPlace> = listOf(SavedPlace.Volumes),
    val selectedKeys: Set<String> = emptySet(),
)

/** 一个标签页：最多两个栏，以及当时活动的栏下标。 */
data class SavedTab(
    val panes: List<SavedPane>,
    val activePane: Int = 0,
)

/** 进程被杀 / 应用重开时要恢复的浏览会话。 */
data class SavedSession(
    val tabs: List<SavedTab>,
    val activeTab: Int = 0,
    val dualMode: Boolean = false,
    val showHidden: Boolean = false,
)

/**
 * 浏览会话的持久化（SharedPreferences `arke_session`）。
 * 保存标签页 / 每栏位置栈 / 选中项 / 双栏与隐藏文件开关，用于进程被系统回收后恢复现场。
 * 写入是异步 `apply`，不阻塞界面线程。
 */
class SessionStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("arke_session", Context.MODE_PRIVATE)

    fun load(): SavedSession? = decode(sp.getString(KEY_SESSION, null))

    fun save(session: SavedSession) {
        sp.edit().putString(KEY_SESSION, encode(session)).apply()
    }

    fun clear() {
        sp.edit().remove(KEY_SESSION).apply()
    }

    companion object {
        private const val KEY_SESSION = "session"
        private const val MAX_TABS = 12
        private const val MAX_PANES = 2
        private const val MAX_STACK = 32
        private const val MAX_SELECTED = 500

        fun encode(session: SavedSession): String {
            val root = JSONObject()
            root.put("v", 1)
            root.put("activeTab", session.activeTab)
            root.put("dualMode", session.dualMode)
            root.put("showHidden", session.showHidden)
            val tabs = JSONArray()
            session.tabs.take(MAX_TABS).forEach { tab ->
                val panes = JSONArray()
                tab.panes.take(MAX_PANES).forEach { pane ->
                    val stack = JSONArray()
                    pane.stack.take(MAX_STACK).forEach { place ->
                        when (place) {
                            SavedPlace.Volumes -> stack.put(JSONObject().put("volumes", true))
                            is SavedPlace.Folder -> stack.put(place.ref.toJson())
                        }
                    }
                    val obj = JSONObject()
                    obj.put("stack", stack)
                    if (pane.selectedKeys.isNotEmpty()) {
                        val selected = JSONArray()
                        pane.selectedKeys.take(MAX_SELECTED).forEach { selected.put(it) }
                        obj.put("selected", selected)
                    }
                    panes.put(obj)
                }
                val obj = JSONObject()
                obj.put("panes", panes)
                obj.put("activePane", tab.activePane)
                tabs.put(obj)
            }
            root.put("tabs", tabs)
            return root.toString()
        }

        fun decode(raw: String?): SavedSession? {
            if (raw.isNullOrEmpty()) return null
            return runCatching {
                val root = JSONObject(raw)
                val tabsArr = root.optJSONArray("tabs") ?: return null
                val tabs = mutableListOf<SavedTab>()
                for (i in 0 until minOf(tabsArr.length(), MAX_TABS)) {
                    val tabObj = tabsArr.optJSONObject(i) ?: continue
                    val panesArr = tabObj.optJSONArray("panes") ?: continue
                    val panes = mutableListOf<SavedPane>()
                    for (j in 0 until minOf(panesArr.length(), MAX_PANES)) {
                        val paneObj = panesArr.optJSONObject(j) ?: continue
                        val stackArr = paneObj.optJSONArray("stack")
                        val stack = mutableListOf<SavedPlace>()
                        if (stackArr != null) {
                            for (k in 0 until minOf(stackArr.length(), MAX_STACK)) {
                                val obj = stackArr.optJSONObject(k) ?: continue
                                if (obj.optBoolean("volumes")) {
                                    stack += SavedPlace.Volumes
                                } else {
                                    parsePlaceRef(obj)?.let { stack += SavedPlace.Folder(it) }
                                }
                            }
                        }
                        if (stack.isEmpty()) stack += SavedPlace.Volumes
                        val selectedArr = paneObj.optJSONArray("selected")
                        val selected = mutableSetOf<String>()
                        if (selectedArr != null) {
                            for (k in 0 until minOf(selectedArr.length(), MAX_SELECTED)) {
                                val key = selectedArr.optString(k)
                                if (key.isNotEmpty()) selected += key
                            }
                        }
                        panes += SavedPane(stack, selected)
                    }
                    if (panes.isEmpty()) continue
                    val activePane = tabObj.optInt("activePane", 0).coerceIn(0, panes.size - 1)
                    tabs += SavedTab(panes, activePane)
                }
                if (tabs.isEmpty()) return null
                SavedSession(
                    tabs = tabs,
                    activeTab = root.optInt("activeTab", 0).coerceIn(0, tabs.size - 1),
                    dualMode = root.optBoolean("dualMode", false),
                    showHidden = root.optBoolean("showHidden", false),
                )
            }.getOrNull()
        }
    }
}
