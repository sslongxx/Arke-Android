package com.arke.android.core.prefs

import android.content.Context
import kotlin.math.abs

/** 预览 PDF 时用哪套阅读器。 */
enum class PdfReaderChoice(val label: String, val description: String) {
    QINGYUE("轻阅版", "推荐：连续滚动、双指缩放、页面总览、跳页、书签、三档夜间模式"),
    ARKE_NATIVE("Arke 原生", "逐页翻页的简单预览（上一页 / 下一页）"),
}

/**
 * 界面字号档位：相对系统字体大小再缩放，只影响文字，不改图标尺寸与布局间距。
 * 档位范围 85%–130%，与手机屏幕宽度相适应。
 */
enum class UiScale(val percent: Int, val label: String) {
    SMALL(85, "小"),
    STANDARD(100, "标准"),
    LARGE(115, "大"),
    EXTRA_LARGE(130, "特大"),
    ;

    val factor: Float get() = percent / 100f

    companion object {
        const val MIN = 85
        const val MAX = 130
        val default: UiScale = STANDARD

        /** 夹取到范围内并对齐到最近的档位。 */
        fun fromPercent(value: Int): UiScale {
            val clamped = value.coerceIn(MIN, MAX)
            return entries.minByOrNull { abs(it.percent - clamped) } ?: default
        }
    }
}

/** 列表密度：决定列表行高、图标大小与网格最小列宽。 */
enum class ListDensity(val id: String, val label: String) {
    COMPACT("compact", "紧凑"),
    STANDARD("standard", "标准"),
    COMFORTABLE("comfortable", "舒适"),
    ;

    companion object {
        val default: ListDensity = STANDARD

        fun byId(id: String?): ListDensity = entries.firstOrNull { it.id == id } ?: default
    }
}

/** 应用级设置，存在应用私有 SharedPreferences（arke_settings）。 */
class AppSettings(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("arke_settings", Context.MODE_PRIVATE)

    var pdfReader: PdfReaderChoice
        get() {
            val name = sp.getString(KEY_PDF_READER, null)
            return PdfReaderChoice.entries.firstOrNull { it.name == name } ?: PdfReaderChoice.QINGYUE
        }
        set(value) {
            sp.edit().putString(KEY_PDF_READER, value.name).apply()
        }

    /** 主题模式（ThemeMode 名称：SYSTEM / LIGHT / DARK）。 */
    var themeMode: String
        get() = sp.getString(KEY_THEME_MODE, null) ?: "SYSTEM"
        set(value) {
            sp.edit().putString(KEY_THEME_MODE, value).apply()
        }

    /** 强调色 id（orange / blue / …）；与 ui.theme.ArkeAccent 对应。 */
    var accent: String
        get() = sp.getString(KEY_ACCENT, null) ?: "orange"
        set(value) {
            sp.edit().putString(KEY_ACCENT, value).apply()
        }

    /** 界面字号档位（默认标准 100%）。 */
    var uiScale: UiScale
        get() = UiScale.fromPercent(sp.getInt(KEY_UI_SCALE, UiScale.default.percent))
        set(value) {
            sp.edit().putInt(KEY_UI_SCALE, value.percent).apply()
        }

    /** 列表密度（默认标准）。 */
    var listDensity: ListDensity
        get() = ListDensity.byId(sp.getString(KEY_LIST_DENSITY, null))
        set(value) {
            sp.edit().putString(KEY_LIST_DENSITY, value.id).apply()
        }

    /** 是否显示隐藏文件（以「.」开头）；从会话恢复迁移后与设置保持一致。 */
    var showHidden: Boolean
        get() = sp.getBoolean(KEY_SHOW_HIDDEN, false)
        set(value) {
            sp.edit().putBoolean(KEY_SHOW_HIDDEN, value).apply()
        }

    /** 列表与网格里是否显示图片 / 视频 / PDF 缩略图（关闭后可省去解码开销）。 */
    var showThumbnails: Boolean
        get() = sp.getBoolean(KEY_SHOW_THUMBNAILS, true)
        set(value) {
            sp.edit().putBoolean(KEY_SHOW_THUMBNAILS, value).apply()
        }

    /** 平板设备启动时是否自动进入双栏（默认关闭，可在设置开启；手动切换后会被会话记住）。 */
    var tabletAutoDual: Boolean
        get() = sp.getBoolean(KEY_TABLET_AUTO_DUAL, false)
        set(value) {
            sp.edit().putBoolean(KEY_TABLET_AUTO_DUAL, value).apply()
        }

    /** 编辑器是否自动换行（默认关闭，与桌面编辑习惯一致）。 */
    var editorWrapLines: Boolean
        get() = sp.getBoolean(KEY_EDITOR_WRAP, false)
        set(value) {
            sp.edit().putBoolean(KEY_EDITOR_WRAP, value).apply()
        }

    /** 最近搜索过的关键词（最新的在前，最多 20 条）。 */
    fun recentQueries(): List<String> =
        sp.getString(KEY_SEARCH_HISTORY, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** 记录一次搜索关键词；同一词去重后放到最前。 */
    fun addQuery(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val next = (listOf(text) + recentQueries().filterNot { it == text }).take(20)
        sp.edit().putString(KEY_SEARCH_HISTORY, next.joinToString("\n")).apply()
    }

    fun clearQueries() {
        sp.edit().remove(KEY_SEARCH_HISTORY).apply()
    }

    companion object {
        private const val KEY_PDF_READER = "pdf_reader"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT = "accent"
        private const val KEY_UI_SCALE = "ui_scale"
        private const val KEY_LIST_DENSITY = "list_density"
        private const val KEY_SHOW_HIDDEN = "show_hidden"
        private const val KEY_SHOW_THUMBNAILS = "show_thumbnails"
        private const val KEY_TABLET_AUTO_DUAL = "tablet_auto_dual"
        private const val KEY_EDITOR_WRAP = "editor_wrap_lines"
    }
}
