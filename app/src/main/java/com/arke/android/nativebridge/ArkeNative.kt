package com.arke.android.nativebridge

import com.arke.android.core.files.SortOrder
import com.arke.android.core.storage.Entry
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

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

    /**
     * 语法高亮：按文件名选语言，返回扁平三元组 `[start, end, kind, ...]`（UTF-16 下标；
     * kind：0 注释 / 1 字符串 / 2 数字 / 3 关键字）。不支持的语言或原生库不可用返回空数组。
     */
    fun highlightTokens(name: String, text: String): IntArray =
        if (loaded && text.isNotEmpty()) {
            runCatching { nativeHighlightTokens(name, text) }.getOrDefault(IntArray(0))
        } else {
            IntArray(0)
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

    // ───────────────────────── 网络位置（SFTP / WebDAV / FTP） ─────────────────────────

    /** 初始化网络模块：指定 known_hosts 与下载缓存目录（不访问网络）。 */
    fun remoteInit(knownHostsPath: String, cacheDir: String): NativeRemoteResult =
        remoteCall { nativeRemoteInit(knownHostsPath, cacheDir) }

    /** 登录 / 验证连接；`allowInsecure` 为 true 时允许 FTP / 纯 HTTP 明文传输。 */
    fun remoteConnect(url: String, password: String?, allowInsecure: Boolean = false): NativeRemoteResult =
        remoteCall { nativeRemoteConnect(url, password, allowInsecure) }

    /** 用户确认后信任服务器的主机指纹。 */
    fun remoteTrustHostKey(hostKey: NativeRemoteHostKey): NativeRemoteResult =
        remoteCall { nativeRemoteTrustHostKey(hostKey.host, hostKey.algorithm, hostKey.fingerprint, hostKey.key) }

    fun remoteDisconnect(url: String): NativeRemoteResult = remoteCall { nativeRemoteDisconnect(url) }

    fun remoteList(url: String): NativeRemoteResult = remoteCall { nativeRemoteList(url) }

    fun remoteStat(url: String): NativeRemoteResult = remoteCall { nativeRemoteStat(url) }

    fun remoteMkdir(url: String): NativeRemoteResult = remoteCall { nativeRemoteMkdir(url) }

    fun remoteCreateEmpty(url: String): NativeRemoteResult = remoteCall { nativeRemoteCreateEmpty(url) }

    fun remoteRename(fromUrl: String, toUrl: String): NativeRemoteResult =
        remoteCall { nativeRemoteRename(fromUrl, toUrl) }

    fun remoteDelete(url: String): NativeRemoteResult = remoteCall { nativeRemoteDelete(url) }

    /** 把远程文件取到本机缓存（按修改时间 / 大小复用），返回本地路径。 */
    fun remoteFetch(url: String): NativeRemoteResult = remoteCall { nativeRemoteFetch(url) }

    /** 下载远程文件到本机路径（覆盖已有文件）。 */
    fun remoteDownload(url: String, localPath: String): NativeRemoteResult =
        remoteCall { nativeRemoteDownload(url, localPath) }

    /** 上传本机文件到远程路径（覆盖同名文件）。 */
    fun remoteUpload(url: String, localPath: String): NativeRemoteResult =
        remoteCall { nativeRemoteUpload(url, localPath) }

    private fun remoteCall(block: () -> String): NativeRemoteResult =
        if (loaded) {
            runCatching { parseRemoteResult(block()) }
                .getOrElse {
                    NativeRemoteResult(
                        error = "远程操作失败：${it.message ?: it.javaClass.simpleName}",
                        errorCode = "other",
                    )
                }
        } else {
            NativeRemoteResult(error = "当前设备 ABI 未包含原生库", errorCode = "other")
        }

    private fun parseRemoteResult(json: String): NativeRemoteResult {
        val root = JSONObject(json)
        if (!root.optBoolean("ok")) {
            return NativeRemoteResult(
                ok = false,
                error = root.optString("error", "远程操作失败"),
                errorCode = root.optString("code").takeIf { it.isNotEmpty() } ?: "other",
                hostKey = parseHostKey(root.optJSONObject("hostKey")),
            )
        }
        val array = root.optJSONArray("items")
        val items = ArrayList<NativeRemoteEntry>(array?.length() ?: 0)
        if (array != null) {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { items += parseRemoteEntry(it) }
            }
        }
        return NativeRemoteResult(
            ok = true,
            entry = root.optJSONObject("entry")?.let { parseRemoteEntry(it) },
            items = items,
            file = if (root.has("file") && !root.isNull("file")) root.optString("file") else null,
        )
    }

    private fun parseRemoteEntry(obj: JSONObject) = NativeRemoteEntry(
        name = obj.optString("name"),
        isDirectory = obj.optBoolean("dir"),
        isLink = obj.optBoolean("link"),
        size = obj.optLong("size"),
        modifiedAt = obj.optLong("modified"),
    )

    private fun parseHostKey(obj: JSONObject?): NativeRemoteHostKey? {
        if (obj == null) return null
        val host = obj.optString("host")
        val fingerprint = obj.optString("fingerprint")
        if (host.isEmpty() && fingerprint.isEmpty()) return null
        return NativeRemoteHostKey(
            host = host,
            algorithm = obj.optString("algorithm"),
            fingerprint = fingerprint,
            key = obj.optString("key"),
        )
    }

    // ───────────────────────── 压缩包与 RAW ─────────────────────────

    /** 按真实路径列压缩包目录（不会把整个压缩包读进内存）；`password` 用于头部加密的 7z。 */
    fun archiveEntriesPath(
        path: String,
        max: Int = 20000,
        password: String? = null,
    ): NativeArchiveListing =
        if (loaded) {
            runCatching { parseArchiveListing(nativeArchiveEntriesPath(path, max, password)) }
                .getOrElse {
                    NativeArchiveListing(
                        error = "读取压缩包失败：${it.message ?: it.javaClass.simpleName}",
                        errorCode = "other",
                    )
                }
        } else {
            NativeArchiveListing(error = "当前设备 ABI 未包含原生库", errorCode = "other")
        }

    private fun parseArchiveListing(json: String): NativeArchiveListing {
        val root = JSONObject(json)
        if (!root.optBoolean("ok")) {
            return NativeArchiveListing(
                error = root.optString("error", "读取压缩包失败"),
                errorCode = root.optString("code").takeIf { it.isNotEmpty() } ?: "other",
            )
        }
        val array = root.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<NativeArchiveItem>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            items += NativeArchiveItem(
                path = item.optString("path"),
                size = item.optLong("size"),
                isDir = item.optBoolean("dir"),
                encrypted = item.optBoolean("encrypted"),
            )
        }
        return NativeArchiveListing(
            ok = true,
            kindLabel = root.optString("kind").ifBlank { "压缩包" },
            files = root.optInt("files"),
            dirs = root.optInt("dirs"),
            size = root.optLong("size"),
            complete = root.optBoolean("complete", true),
            changeable = root.optBoolean("changeable"),
            changeError = root.optString("changeError").takeIf { it.isNotEmpty() && !root.isNull("changeError") },
            encrypted = root.optBoolean("encrypted"),
            passwordSupported = root.optBoolean("passwordSupported"),
            items = items,
        )
    }

    /** 启动后台解压（一次只能一个任务）；`password` 用于加密的 zip / 7z。 */
    fun archiveExtractStart(
        archivePath: String,
        destPath: String,
        password: String? = null,
    ): NativeExtractStart =
        if (!loaded) {
            NativeExtractStart(ok = false, error = "当前设备 ABI 未包含原生库")
        } else {
            runCatching {
                val root = JSONObject(nativeArchiveExtractStart(archivePath, destPath, password))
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

    /** 把压缩包里单个文件取到 destDir，用于直接预览；`password` 用于加密条目。 */
    fun archiveExtractOne(
        archivePath: String,
        entryPath: String,
        destDir: String,
        password: String? = null,
    ): NativeExtractOne =
        if (!loaded) {
            NativeExtractOne(ok = false, error = "当前设备 ABI 未包含原生库", errorCode = "other")
        } else {
            runCatching {
                val root = JSONObject(nativeArchiveExtractOne(archivePath, entryPath, destDir, password))
                NativeExtractOne(
                    ok = root.optBoolean("ok"),
                    file = root.optString("file").takeIf { it.isNotEmpty() },
                    error = root.optString("error").takeIf { it.isNotEmpty() },
                    errorCode = root.optString("code").takeIf { it.isNotEmpty() },
                )
            }.getOrElse {
                NativeExtractOne(
                    ok = false,
                    error = it.message ?: it.javaClass.simpleName,
                    errorCode = "other",
                )
            }
        }

    /** 修改 zip：`opsJson` 为 `[{"op":"add"|"move"|"mkdir"|"delete",...}]`。 */
    fun archiveChange(
        archivePath: String,
        opsJson: String,
        password: String? = null,
    ): NativeArchiveChangeResult =
        if (!loaded) {
            NativeArchiveChangeResult(ok = false, error = "当前设备 ABI 未包含原生库", errorCode = "other")
        } else {
            runCatching {
                val root = JSONObject(nativeArchiveChange(archivePath, opsJson, password))
                NativeArchiveChangeResult(
                    ok = root.optBoolean("ok"),
                    files = root.optInt("files"),
                    dirs = root.optInt("dirs"),
                    moved = root.optInt("moved"),
                    deleted = root.optInt("deleted"),
                    error = root.optString("error").takeIf { it.isNotEmpty() },
                    errorCode = root.optString("code").takeIf { it.isNotEmpty() },
                )
            }.getOrElse {
                NativeArchiveChangeResult(
                    ok = false,
                    error = it.message ?: it.javaClass.simpleName,
                    errorCode = "other",
                )
            }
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

    private external fun nativeRemoteInit(knownHostsPath: String, cacheDir: String): String

    private external fun nativeRemoteConnect(url: String, password: String?, allowInsecure: Boolean): String

    private external fun nativeRemoteTrustHostKey(host: String, algorithm: String, fingerprint: String, key: String): String

    private external fun nativeRemoteDisconnect(url: String): String

    private external fun nativeRemoteList(url: String): String

    private external fun nativeRemoteStat(url: String): String

    private external fun nativeRemoteMkdir(url: String): String

    private external fun nativeRemoteCreateEmpty(url: String): String

    private external fun nativeRemoteRename(fromUrl: String, toUrl: String): String

    private external fun nativeRemoteDelete(url: String): String

    private external fun nativeRemoteFetch(url: String): String

    private external fun nativeRemoteDownload(url: String, localPath: String): String

    private external fun nativeRemoteUpload(url: String, localPath: String): String

    private external fun nativeArchiveEntriesPath(path: String, max: Int, password: String?): String

    private external fun nativeArchiveExtractStart(archivePath: String, destPath: String, password: String?): String

    private external fun nativeArchiveExtractStatus(): String

    private external fun nativeArchiveExtractCancel()

    private external fun nativeArchiveExtractOne(
        archivePath: String,
        entryPath: String,
        destDir: String,
        password: String?,
    ): String

    private external fun nativeArchiveChange(archivePath: String, opsJson: String, password: String?): String

    private external fun nativeRawPreview(path: String): ByteArray?

    private external fun nativeRawInfo(path: String): String

    private external fun nativeVersion(): String

    private external fun nativePreviewMarkdown(name: String, bytes: ByteArray): String

    private external fun nativeHighlightTokens(name: String, text: String): IntArray

    private external fun nativePreviewOffice(name: String, bytes: ByteArray): String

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
