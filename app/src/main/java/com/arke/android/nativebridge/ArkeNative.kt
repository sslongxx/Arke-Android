package com.arke.android.nativebridge

import com.arke.android.core.storage.Entry
import com.arke.android.core.files.SortOrder
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/** 递归搜索的一条命中。`modifiedAt` 为 0 表示未知；`snippet` 只在 `content:` 搜索时存在。 */
data class NativeSearchHit(
    val rel: String,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val modifiedAt: Long,
    val snippet: String?,
)

/** 一次搜索的最新快照，字段与 Rust 侧 `catalog::Snapshot` 对应。 */
data class NativeSearchSnapshot(
    val generation: Long,
    val matched: Int,
    val scanned: Long,
    val errors: Int,
    val searching: Boolean,
    val truncated: Boolean,
    val contents: Boolean,
    val read: Long,
    val similar: Int,
    val hits: List<NativeSearchHit>,
)

/** 全盘索引状态，字段与 Rust 侧 `index::index_status_json` 对应。`scanning` 为 null 表示不在扫描。 */
data class NativeIndexStatus(
    val active: Boolean,
    val ready: Boolean,
    val count: Int,
    val scanning: Long?,
    val live: Boolean,
    val waiting: Boolean,
    val partial: Boolean,
)

/** 全盘索引的一条命中，`path` 是绝对路径；`modifiedAt` 未知为 -1。 */
data class NativeIndexHit(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modifiedAt: Long,
)

data class NativeIndexResult(val hits: List<NativeIndexHit>, val truncated: Boolean)

/** 压缩包目录里的一项，字段与 Rust 侧 `archive::entries_*` 对应。 */
data class NativeArchiveItem(val path: String, val size: Long, val isDir: Boolean)

/** 压缩包目录列表。 */
data class NativeArchiveListing(
    val ok: Boolean = false,
    val kindLabel: String = "压缩包",
    val files: Int = 0,
    val dirs: Int = 0,
    val size: Long = 0,
    val complete: Boolean = true,
    val items: List<NativeArchiveItem> = emptyList(),
    val error: String? = null,
)

/** 启动后台解压的结果。 */
data class NativeExtractStart(val ok: Boolean, val error: String? = null)

/** 后台解压进度（轮询快照）。 */
data class NativeExtractStatus(
    val started: Boolean = false,
    val running: Boolean = false,
    val finished: Boolean = false,
    val done: Long = 0,
    val total: Long = 0,
    val files: Int = 0,
    val dirs: Int = 0,
    val skippedExisting: Int = 0,
    val skippedUnsafe: Int = 0,
    val cancelled: Boolean = false,
    val error: String? = null,
    val dest: String = "",
)

/** 把压缩包内单个文件取到缓存目录的结果。 */
data class NativeExtractOne(val ok: Boolean, val file: String? = null, val error: String? = null)

/** RAW 嵌入预览的方向与拍摄信息。 */
data class NativeRawInfo(
    val ok: Boolean = false,
    val orientation: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    val lines: List<String> = emptyList(),
    val error: String? = null,
)

/**
 * Rust 桥接层（rust/arke-android-bridge）的 Kotlin 入口。
 *
 * 原生库加载失败时不崩溃，返回可读的降级文案 / null，界面各自有兜底。
 */
object ArkeNative {
    private val loaded: Boolean = runCatching { System.loadLibrary("arke_android") }.isSuccess

    val isLoaded: Boolean get() = loaded

    fun version(): String =
        if (loaded) {
            runCatching { nativeVersion() }.getOrDefault("原生库已加载，但读取版本失败")
        } else {
            "原生库未加载（当前 ABI 未打包 .so）"
        }

    /** 走 arke-formats 的 Markdown + 编码识别 + 高亮管线，返回整页 HTML。 */
    fun previewMarkdown(name: String, bytes: ByteArray): String =
        if (loaded) {
            runCatching { nativePreviewMarkdown(name, bytes) }
                .getOrElse { fallbackError("原生预览失败：${it.message ?: it.javaClass.simpleName}") }
        } else {
            fallbackError("当前设备 ABI 未包含原生库（毛坯版只编了 arm64-v8a 与 x86_64）")
        }

    /** docx / xlsx / pptx → 整页 HTML（走 arke-formats::office）。 */
    fun previewOffice(name: String, bytes: ByteArray): String =
        if (loaded) {
            runCatching { nativePreviewOffice(name, bytes) }
                .getOrElse { fallbackError("原生 Office 预览失败：${it.message ?: it.javaClass.simpleName}") }
        } else {
            fallbackError("当前设备 ABI 未包含原生库")
        }

    /** zip / tar / tar.gz / 7z → 目录列表 HTML（走 arke-core::archive::list）。 */
    fun archiveList(name: String, bytes: ByteArray): String =
        if (loaded) {
            runCatching { nativeArchiveList(name, bytes) }
                .getOrElse { fallbackError("原生压缩包预览失败：${it.message ?: it.javaClass.simpleName}") }
        } else {
            fallbackError("当前设备 ABI 未包含原生库")
        }

    /** 图片文件头 → 「尺寸：… / 相机：…」文本；读不到返回空串。 */
    fun photoInfo(head: ByteArray): String =
        if (loaded) {
            runCatching { nativePhotoInfo(head) }.getOrDefault("")
        } else {
            ""
        }

    /** EPUB 封面图片字节；没有封面返回 null。 */
    fun epubCover(bytes: ByteArray): ByteArray? =
        if (loaded) {
            runCatching { nativeEpubCover(bytes) }.getOrNull()
        } else {
            null
        }

    // ───────────────────────── 目录模型：排序 / 筛选 / 搜索 ─────────────────────────

    /** 按 arke-core 的 SortSpec 返回排好序的原始下标；原生库不可用或出错返回 null。 */
    fun sortIndices(order: SortOrder, entries: List<Entry>): IntArray? {
        if (!loaded || entries.isEmpty()) return null
        return runCatching {
            nativeSortEntries(
                namesOf(entries),
                kindsOf(entries),
                sizesOf(entries),
                modifiedOf(entries),
                intArrayOf(
                    order.column.code,
                    if (order.ascending) 1 else 0,
                    if (order.mixed) 1 else 0,
                    -1,
                    1,
                ),
            )
        }.getOrNull()
    }

    /**
     * 当前目录筛选：返回 `[similar 数, idx0, idx1, ...]`（filter_by_query 的结果下标）。
     * 原生库不可用或出错返回 null。
     */
    fun filterIndices(entries: List<Entry>, query: String, similar: Boolean = true): IntArray? {
        if (!loaded || entries.isEmpty()) return null
        val nowMs = System.currentTimeMillis()
        return runCatching {
            nativeFilterEntries(
                namesOf(entries),
                kindsOf(entries),
                sizesOf(entries),
                modifiedOf(entries),
                query,
                nowMs / 1000,
                TimeZone.getDefault().getOffset(nowMs) / 1000,
                similar,
            )
        }.getOrNull()
    }

    /** 启动（或重新启动）递归搜索，返回 generation；原生库不可用或失败返回 -1。 */
    fun searchStart(root: String, showHidden: Boolean, query: String): Long {
        if (!loaded) return -1
        val nowMs = System.currentTimeMillis()
        return runCatching {
            nativeSearchStart(root, showHidden, query, nowMs / 1000, TimeZone.getDefault().getOffset(nowMs) / 1000)
        }.getOrDefault(-1)
    }

    /** 只改关键词（同一根目录、同一隐藏设置下复用已遍历的条目），返回新的 generation。 */
    fun searchSetQuery(query: String): Long {
        if (!loaded) return -1
        val nowMs = System.currentTimeMillis()
        return runCatching {
            nativeSearchSetQuery(query, nowMs / 1000, TimeZone.getDefault().getOffset(nowMs) / 1000)
        }.getOrDefault(-1)
    }

    fun searchStop() {
        if (loaded) runCatching { nativeSearchStop() }
    }

    /** 读取当前搜索快照；还没开始过或解析失败返回 null。 */
    fun searchPoll(): NativeSearchSnapshot? {
        if (!loaded) return null
        val json = runCatching { nativeSearchPoll() }.getOrNull() ?: return null
        return runCatching {
            val root = JSONObject(json)
            val array = root.optJSONArray("hits")
            val hits = ArrayList<NativeSearchHit>(array?.length() ?: 0)
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    hits += NativeSearchHit(
                        rel = item.optString("rel"),
                        name = item.optString("name"),
                        isDir = item.optBoolean("isDir"),
                        size = item.optLong("size"),
                        modifiedAt = item.optLong("modified", -1L),
                        snippet = if (item.has("snippet")) item.optString("snippet") else null,
                    )
                }
            }
            NativeSearchSnapshot(
                generation = root.optLong("generation"),
                matched = root.optInt("matched"),
                scanned = root.optLong("scanned"),
                errors = root.optInt("errors"),
                searching = root.optBoolean("searching"),
                truncated = root.optBoolean("truncated"),
                contents = root.optBoolean("contents"),
                read = root.optLong("read"),
                similar = root.optInt("similar"),
                hits = hits,
            )
        }.getOrNull()
    }

    // ───────────────────────── 全盘持久索引 ─────────────────────────

    /** 启动或复用全盘索引服务。缓存写到 [cachePath]，根目录或缓存变化会重启。 */
    fun indexStart(cachePath: String, roots: Array<String>, maxItems: Int = 300_000): Boolean {
        if (!loaded) return false
        return runCatching { nativeIndexStart(cachePath, roots, maxItems) }.getOrDefault(false)
    }

    /** 读取索引状态；未启动或解析失败返回 null。 */
    fun indexStatus(): NativeIndexStatus? {
        if (!loaded) return null
        val json = runCatching { nativeIndexStatus() }.getOrNull() ?: return null
        return runCatching {
            val root = JSONObject(json)
            NativeIndexStatus(
                active = root.optBoolean("active"),
                ready = root.optBoolean("ready"),
                count = root.optInt("count"),
                scanning = if (root.isNull("scanning")) null else root.optLong("scanning"),
                live = root.optBoolean("live"),
                waiting = root.optBoolean("waiting"),
                partial = root.optBoolean("partial"),
            )
        }.getOrNull()
    }

    /** 在索引里查询（只按名称与筛选条件，不读文件内容）；不可用或失败返回 null。 */
    fun indexQuery(query: String, limit: Int = 300, showHidden: Boolean = false): NativeIndexResult? {
        if (!loaded) return null
        val nowMs = System.currentTimeMillis()
        val json = runCatching {
            nativeIndexQuery(
                query,
                limit,
                showHidden,
                nowMs / 1000,
                TimeZone.getDefault().getOffset(nowMs) / 1000,
            )
        }.getOrNull() ?: return null
        return runCatching {
            val root = JSONObject(json)
            val array = root.optJSONArray("hits")
            val hits = ArrayList<NativeIndexHit>(array?.length() ?: 0)
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    hits += NativeIndexHit(
                        name = item.optString("name"),
                        path = item.optString("path"),
                        isDir = item.optBoolean("isDir"),
                        size = item.optLong("size"),
                        modifiedAt = item.optLong("modified", -1L),
                    )
                }
            }
            NativeIndexResult(hits = hits, truncated = root.optBoolean("truncated"))
        }.getOrNull()
    }

    /** 请求后台重建全盘索引。 */
    fun indexRebuild(): Boolean {
        if (!loaded) return false
        return runCatching { nativeIndexRebuild() }.getOrDefault(false)
    }

    private fun namesOf(entries: List<Entry>) = Array(entries.size) { entries[it].name }

    private fun kindsOf(entries: List<Entry>) = IntArray(entries.size) { if (entries[it].isDirectory) 1 else 0 }

    private fun sizesOf(entries: List<Entry>) = LongArray(entries.size) { entries[it].sizeBytes ?: 0L }

    private fun modifiedOf(entries: List<Entry>) = LongArray(entries.size) { entries[it].modifiedAt ?: -1L }

    // ───────────────────────── 压缩包与 RAW ─────────────────────────

    /** 按真实路径列压缩包目录（不会把整个压缩包读进内存）。 */
    fun archiveEntriesPath(path: String, max: Int = 20000): NativeArchiveListing =
        if (loaded) {
            runCatching { parseArchiveListing(nativeArchiveEntriesPath(path, max)) }
                .getOrElse { NativeArchiveListing(error = "读取压缩包失败：${it.message ?: it.javaClass.simpleName}") }
        } else {
            NativeArchiveListing(error = "当前设备 ABI 未包含原生库")
        }

    /** 用内存字节列压缩包目录（SAF 来源且文件不大时）。 */
    fun archiveEntriesBytes(name: String, bytes: ByteArray, max: Int = 20000): NativeArchiveListing =
        if (loaded) {
            runCatching { parseArchiveListing(nativeArchiveEntriesBytes(name, bytes, max)) }
                .getOrElse { NativeArchiveListing(error = "读取压缩包失败：${it.message ?: it.javaClass.simpleName}") }
        } else {
            NativeArchiveListing(error = "当前设备 ABI 未包含原生库")
        }

    private fun parseArchiveListing(json: String): NativeArchiveListing {
        val root = JSONObject(json)
        if (!root.optBoolean("ok")) {
            return NativeArchiveListing(error = root.optString("error", "读取压缩包失败"))
        }
        val array = root.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<NativeArchiveItem>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            items += NativeArchiveItem(
                path = item.optString("path"),
                size = item.optLong("size"),
                isDir = item.optBoolean("dir"),
            )
        }
        return NativeArchiveListing(
            ok = true,
            kindLabel = root.optString("kind").ifBlank { "压缩包" },
            files = root.optInt("files"),
            dirs = root.optInt("dirs"),
            size = root.optLong("size"),
            complete = root.optBoolean("complete", true),
            items = items,
        )
    }

    /** 启动后台解压（一次只能一个任务）。 */
    fun archiveExtractStart(archivePath: String, destPath: String): NativeExtractStart =
        if (!loaded) {
            NativeExtractStart(ok = false, error = "当前设备 ABI 未包含原生库")
        } else {
            runCatching {
                val root = JSONObject(nativeArchiveExtractStart(archivePath, destPath))
                NativeExtractStart(root.optBoolean("ok"), root.optString("error").takeIf { it.isNotEmpty() })
            }.getOrElse { NativeExtractStart(ok = false, error = "启动解压失败：${it.message ?: it.javaClass.simpleName}") }
        }

    /** 读取解压进度；还没开始过返回 null。 */
    fun archiveExtractStatus(): NativeExtractStatus? {
        if (!loaded) return null
        return runCatching {
            val root = JSONObject(nativeArchiveExtractStatus())
            NativeExtractStatus(
                started = root.optBoolean("started"),
                running = root.optBoolean("running"),
                finished = root.optBoolean("finished"),
                done = root.optLong("done"),
                total = root.optLong("total"),
                files = root.optInt("files"),
                dirs = root.optInt("dirs"),
                skippedExisting = root.optInt("skippedExisting"),
                skippedUnsafe = root.optInt("skippedUnsafe"),
                cancelled = root.optBoolean("cancelled"),
                error = if (root.isNull("error")) null else root.optString("error"),
                dest = root.optString("dest"),
            )
        }.getOrNull()
    }

    /** 请求取消正在进行的解压。 */
    fun archiveExtractCancel() {
        if (loaded) runCatching { nativeArchiveExtractCancel() }
    }

    /** 把压缩包里单个文件取到 destDir，用于直接预览。 */
    fun archiveExtractOne(archivePath: String, entryPath: String, destDir: String): NativeExtractOne =
        if (!loaded) {
            NativeExtractOne(ok = false, error = "当前设备 ABI 未包含原生库")
        } else {
            runCatching {
                val root = JSONObject(nativeArchiveExtractOne(archivePath, entryPath, destDir))
                NativeExtractOne(
                    ok = root.optBoolean("ok"),
                    file = root.optString("file").takeIf { it.isNotEmpty() },
                    error = root.optString("error").takeIf { it.isNotEmpty() },
                )
            }.getOrElse { NativeExtractOne(ok = false, error = it.message ?: it.javaClass.simpleName) }
        }

    /** RAW 内嵌 JPEG 预览字节；没有返回 null。 */
    fun rawPreview(path: String): ByteArray? {
        if (!loaded) return null
        return runCatching { nativeRawPreview(path) }.getOrNull()
    }

    /** RAW 的方向与拍摄信息。 */
    fun rawInfo(path: String): NativeRawInfo {
        if (!loaded) return NativeRawInfo(error = "当前设备 ABI 未包含原生库")
        return runCatching {
            val root = JSONObject(nativeRawInfo(path))
            if (!root.optBoolean("ok")) {
                return@runCatching NativeRawInfo(error = root.optString("error", "这个 RAW 文件里没有可显示的预览"))
            }
            val linesJson = root.optJSONArray("lines") ?: JSONArray()
            val lines = ArrayList<String>(linesJson.length())
            for (i in 0 until linesJson.length()) lines += linesJson.optString(i)
            NativeRawInfo(
                ok = true,
                orientation = root.optInt("orientation", 1).coerceIn(1, 8),
                width = root.optInt("width"),
                height = root.optInt("height"),
                lines = lines,
            )
        }.getOrElse { NativeRawInfo(error = "读取 RAW 信息失败：${it.message ?: it.javaClass.simpleName}") }
    }

    private external fun nativeArchiveEntriesPath(path: String, max: Int): String

    private external fun nativeArchiveEntriesBytes(name: String, bytes: ByteArray, max: Int): String

    private external fun nativeArchiveExtractStart(archivePath: String, destPath: String): String

    private external fun nativeArchiveExtractStatus(): String

    private external fun nativeArchiveExtractCancel()

    private external fun nativeArchiveExtractOne(archivePath: String, entryPath: String, destDir: String): String

    private external fun nativeRawPreview(path: String): ByteArray?

    private external fun nativeRawInfo(path: String): String

    private external fun nativeVersion(): String

    private external fun nativePreviewMarkdown(name: String, bytes: ByteArray): String

    private external fun nativePreviewOffice(name: String, bytes: ByteArray): String

    private external fun nativeArchiveList(name: String, bytes: ByteArray): String

    private external fun nativePhotoInfo(head: ByteArray): String

    private external fun nativeEpubCover(bytes: ByteArray): ByteArray?

    private external fun nativeSortEntries(
        names: Array<String>,
        kinds: IntArray,
        sizes: LongArray,
        modified: LongArray,
        options: IntArray,
    ): IntArray?

    private external fun nativeFilterEntries(
        names: Array<String>,
        kinds: IntArray,
        sizes: LongArray,
        modified: LongArray,
        query: String,
        nowSec: Long,
        tzOffsetSec: Int,
        similar: Boolean,
    ): IntArray?

    private external fun nativeSearchStart(
        root: String,
        showHidden: Boolean,
        query: String,
        nowSec: Long,
        tzOffsetSec: Int,
    ): Long

    private external fun nativeSearchSetQuery(query: String, nowSec: Long, tzOffsetSec: Int): Long

    private external fun nativeSearchStop()

    private external fun nativeSearchPoll(): String

    private external fun nativeIndexStart(cachePath: String, roots: Array<String>, maxItems: Int): Boolean

    private external fun nativeIndexStatus(): String

    private external fun nativeIndexQuery(
        query: String,
        limit: Int,
        showHidden: Boolean,
        nowSec: Long,
        tzOffsetSec: Int,
    ): String

    private external fun nativeIndexRebuild(): Boolean

    private fun fallbackError(message: String): String =
        "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<style>body{margin:0;padding:24px;font-family:system-ui,sans-serif;line-height:1.7;" +
            "color:#9a3412;background:#fffdfb}.box{padding:14px 16px;border:1px solid #f3d3bd;" +
            "background:#fdf3ec;border-radius:10px}</style></head><body>" +
            "<div class=\"box\">${escapeHtml(message)}</div></body></html>"

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
