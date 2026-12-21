package com.arke.android.core.files

/** 按扩展名判断预览方式；真正解析仍交给 Android 解码器或 Rust 内核。 */
enum class FileKind { TEXT, IMAGE, RAW, SVG, VIDEO, AUDIO, PDF, EPUB, OFFICE, ARCHIVE, UNKNOWN }

/** 可当文本预览 / 编辑的扩展名：纯文本、配置、网页与常见源码；空串表示无扩展名（如 Makefile、hosts）。 */
private val TEXT_EXT = setOf(
    // 纯文本与文档
    "txt", "text", "md", "markdown", "rst", "log", "csv", "tsv", "srt", "ass", "vtt",
    // 配置与数据
    "json", "jsonc", "json5", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties",
    "env", "gitignore", "editorconfig", "plist",
    // 网页
    "html", "htm", "xhtml", "css", "scss", "sass", "less", "vue", "svelte",
    // 源码与脚本
    "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "cs", "java", "kt", "kts", "gradle", "groovy",
    "scala", "go", "rs", "py", "pyw", "pyi", "rb", "php", "swift", "dart", "lua", "pl", "r",
    "m", "mm", "zig", "js", "jsx", "mjs", "cjs", "ts", "tsx", "sql", "sh", "bash", "zsh", "fish",
    "bat", "cmd", "ps1", "psm1", "mk", "cmake", "",
)
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
private val RAW_EXT = setOf(
    "3fr", "arw", "cr2", "cr3", "dcr", "dng", "erf", "iiq", "kdc", "mef",
    "mos", "nef", "nrw", "orf", "pef", "raf", "raw", "rw2", "rwl", "srw",
)
private val SVG_EXT = setOf("svg")
private val VIDEO_EXT = setOf("mp4", "m4v", "mkv", "webm", "3gp", "3g2", "mov", "ts")
private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "amr", "mid", "midi")
private val ARCHIVE_EXT = setOf("zip", "7z", "tar", "gz", "tgz", "xz", "txz", "bz2", "tbz", "tbz2", "zst", "tzst", "rar")
private val OFFICE_EXT = setOf(
    // OOXML
    "docx", "docm", "dotx", "dotm",
    "xlsx", "xlsm", "xltx", "xltm",
    "pptx", "pptm", "ppsx", "ppsm", "potx", "potm",
    // 旧二进制格式：路由到 Office 预览页，由内核给出“暂不支持”的说明
    "doc", "xls", "ppt",
)

fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

fun isImageFile(name: String): Boolean = extensionOf(name) in IMAGE_EXT

fun isVideoFile(name: String): Boolean = extensionOf(name) in VIDEO_EXT

fun fileKindOf(name: String): FileKind {
    val ext = extensionOf(name)
    return when {
        ext in TEXT_EXT -> FileKind.TEXT
        ext in IMAGE_EXT -> FileKind.IMAGE
        ext in RAW_EXT -> FileKind.RAW
        ext in SVG_EXT -> FileKind.SVG
        ext in VIDEO_EXT -> FileKind.VIDEO
        ext in AUDIO_EXT -> FileKind.AUDIO
        ext == "pdf" -> FileKind.PDF
        ext == "epub" -> FileKind.EPUB
        ext in OFFICE_EXT -> FileKind.OFFICE
        ext in ARCHIVE_EXT -> FileKind.ARCHIVE
        else -> FileKind.UNKNOWN
    }
}
