package com.arke.android.nativebridge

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

/** 压缩包目录里的一项，字段与 Rust 侧 `archive::entries_path_json` 对应。 */
data class NativeArchiveItem(
    val path: String,
    val size: Long,
    val isDir: Boolean,
    val encrypted: Boolean = false,
)

/** 压缩包目录列表。`errorCode` 为 `encrypted` / `wrong_password` 等稳定错误码。 */
data class NativeArchiveListing(
    val ok: Boolean = false,
    val kindLabel: String = "压缩包",
    val files: Int = 0,
    val dirs: Int = 0,
    val size: Long = 0,
    val complete: Boolean = true,
    val changeable: Boolean = false,
    val changeError: String? = null,
    val encrypted: Boolean = false,
    val passwordSupported: Boolean = false,
    val items: List<NativeArchiveItem> = emptyList(),
    val error: String? = null,
    val errorCode: String? = null,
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
data class NativeExtractOne(
    val ok: Boolean,
    val file: String? = null,
    val error: String? = null,
    val errorCode: String? = null,
)

/** zip 包内修改（增删改名 / 新建文件夹）的结果。 */
data class NativeArchiveChangeResult(
    val ok: Boolean,
    val files: Int = 0,
    val dirs: Int = 0,
    val moved: Int = 0,
    val deleted: Int = 0,
    val error: String? = null,
    val errorCode: String? = null,
)

/** 网络位置（SFTP / WebDAV / FTP）里的一项；`modifiedAt` 为 0 表示未知。 */
data class NativeRemoteEntry(
    val name: String,
    val isDirectory: Boolean,
    val isLink: Boolean = false,
    val size: Long = 0,
    val modifiedAt: Long = 0,
)

/** 首次连接或指纹变化时服务器出示的主机指纹（需要用户确认后信任）。 */
data class NativeRemoteHostKey(
    val host: String,
    val algorithm: String,
    val fingerprint: String,
    val key: String,
)

/**
 * 所有网络位置操作的统一结果：成功时 `entry` / `items` / `file` 视操作而定；
 * 失败时 `error` 是中文提示，`errorCode` 是稳定错误码（`login_failed` / `host_unknown` /
 * `host_changed` / `insecure` / `certificate` / `no_host` / `unreachable` / `timeout` /
 * `lost` / `needs_login` / `not_found` / `denied` / `exists` / `too_large` / `read_only` /
 * `unsupported` / `no_space` / `cancelled` / `format` / `server` / `other`）。
 */
data class NativeRemoteResult(
    val ok: Boolean = false,
    val error: String? = null,
    val errorCode: String? = null,
    val hostKey: NativeRemoteHostKey? = null,
    val entry: NativeRemoteEntry? = null,
    val items: List<NativeRemoteEntry> = emptyList(),
    val file: String? = null,
)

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
