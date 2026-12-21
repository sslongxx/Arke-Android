package com.arke.android.core.remote

import com.arke.android.nativebridge.NativeRemoteHostKey
import java.io.IOException
import org.json.JSONObject

/** 网络位置协议。`scheme` 是 [RemoteUrls] 使用的 URL 协议名。 */
enum class RemoteProtocol(
    val label: String,
    val scheme: String,
    val defaultPort: Int,
    val encrypted: Boolean,
) {
    SFTP("SFTP", "sftp", 22, true),
    WEBDAV_HTTPS("WebDAV（HTTPS）", "https", 443, true),
    WEBDAV_HTTP("WebDAV（HTTP）", "http", 80, false),
    FTP("FTP", "ftp", 21, false),
    ;

    /** 明文协议（纯 HTTP / FTP）：连接前必须让用户确认。 */
    val needsInsecureConfirm: Boolean get() = !encrypted

    companion object {
        fun byScheme(scheme: String): RemoteProtocol? =
            entries.firstOrNull { it.scheme.equals(scheme, ignoreCase = true) }
    }
}

/** 保存下来的一个网络位置连接（不含密码；密码由 [RemoteStore] 用 Android Keystore 加密另存）。 */
data class RemoteConnection(
    val id: String,
    val label: String,
    val protocol: RemoteProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val user: String = "",
    val path: String = "/",
    val allowInsecure: Boolean = false,
    val rememberPassword: Boolean = false,
) {
    /** 连接根目录的规范 URL，例如 `sftp://alice@nas/home/alice`（根目录省略尾斜杠）。 */
    val rootUrl: String get() = RemoteUrls.build(protocol.scheme, user, host, port, path)

    val origin: String get() = RemoteUrls.origin(rootUrl)

    /** 列表里的副标题：协议 · 用户名@主机[:端口]。 */
    val subtitle: String
        get() = buildString {
            append(protocol.label)
            append(" · ")
            if (user.isNotEmpty()) append(user).append('@')
            append(host)
            if (port != protocol.defaultPort) append(':').append(port)
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("protocol", protocol.name)
        put("host", host)
        put("port", port)
        put("user", user)
        put("path", path)
        put("allowInsecure", allowInsecure)
        put("rememberPassword", rememberPassword)
    }

    companion object {
        fun fromJson(obj: JSONObject?): RemoteConnection? {
            if (obj == null) return null
            val protocol = runCatching { RemoteProtocol.valueOf(obj.optString("protocol")) }.getOrNull()
                ?: return null
            val host = obj.optString("host").trim()
            if (host.isEmpty()) return null
            val port = obj.optInt("port", protocol.defaultPort).takeIf { it in 1..65535 } ?: protocol.defaultPort
            val path = RemoteUrls.normalize(obj.optString("path").ifEmpty { "/" })
            return RemoteConnection(
                id = obj.optString("id").takeIf { it.isNotEmpty() } ?: "$host:${path}",
                label = obj.optString("label").ifBlank { obj.optString("host") },
                protocol = protocol,
                host = host,
                port = port,
                user = obj.optString("user"),
                path = path,
                allowInsecure = obj.optBoolean("allowInsecure"),
                rememberPassword = obj.optBoolean("rememberPassword"),
            )
        }
    }
}

/** 网络操作失败：`code` 与 Rust 侧稳定错误码一致，`hostKey` 只在主机指纹相关错误时有值。 */
class RemoteException(
    val code: String,
    val hostKey: NativeRemoteHostKey? = null,
    message: String,
) : IOException(message)

/**
 * 远程 URL 的纯字符串工具（对应上游 `arke_core::remote::RemoteUrl`）：
 * 规范形式 `scheme://user@host[:port]/path`，根目录省略尾斜杠，路径名保持原样（不做百分号编码）。
 * 不访问网络，可在单测里直接验证。
 */
object RemoteUrls {
    private val SCHEMES = setOf("sftp", "http", "https", "ftp")

    data class Parts(
        val scheme: String,
        val user: String?,
        val host: String,
        val port: Int,
        val path: String,
    )

    fun defaultPort(scheme: String): Int = when (scheme.lowercase()) {
        "sftp" -> 22
        "http" -> 80
        "https" -> 443
        "ftp" -> 21
        else -> 0
    }

    /** 是否是我们支持的远程 URL（`sftp://`、`http://`、`https://`、`ftp://`，且含合法主机）。 */
    fun isRemoteUrl(text: String): Boolean = parse(text) != null

    /** 把路径里的 `.`、`..`、重复 `/` 与 `\` 归一成以 `/` 开头、无尾斜杠的绝对路径。 */
    fun normalize(raw: String): String {
        val parts = ArrayList<String>()
        for (part in raw.split('/', '\\')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += part
            }
        }
        if (parts.isEmpty()) return "/"
        return parts.joinToString(prefix = "/", separator = "/")
    }

    fun parse(url: String): Parts? {
        val trimmed = url.trim()
        val colon = trimmed.indexOf("://")
        if (colon <= 0) return null
        val scheme = trimmed.substring(0, colon).lowercase()
        if (scheme !in SCHEMES) return null
        val rest = trimmed.substring(colon + 3)
        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        val rawPath = if (slash >= 0) rest.substring(slash) else "/"
        val at = authority.lastIndexOf('@')
        val user = if (at >= 0) authority.substring(0, at).takeIf { it.isNotEmpty() } else null
        val hostPort = if (at >= 0) authority.substring(at + 1) else authority
        val host: String
        val portText: String?
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            host = hostPort.substring(1, close)
            portText = hostPort.substring(close + 1).removePrefix(":").takeIf { it.isNotEmpty() }
        } else {
            val c = hostPort.lastIndexOf(':')
            if (c >= 0) {
                host = hostPort.substring(0, c)
                portText = hostPort.substring(c + 1).takeIf { it.isNotEmpty() }
            } else {
                host = hostPort
                portText = null
            }
        }
        if (host.isEmpty()) return null
        val port = portText?.toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPort(scheme)
        return Parts(scheme, user, host.lowercase(), port, normalize(rawPath))
    }

    private fun hostPort(parts: Parts): String {
        val host = if (parts.host.contains(':')) "[${parts.host}]" else parts.host
        return if (parts.port == defaultPort(parts.scheme)) host else "$host:${parts.port}"
    }

    /** `scheme://user@host[:port]`：同一台服务器的连接标识（不含路径）。 */
    fun origin(url: String): String {
        val parts = parse(url) ?: return url.trimEnd('/')
        return buildString {
            append(parts.scheme).append("://")
            parts.user?.let { append(it).append('@') }
            append(hostPort(parts))
        }
    }

    /** 按字段拼出规范 URL；路径为根目录时不带尾斜杠。 */
    fun build(scheme: String, user: String?, host: String, port: Int, path: String): String {
        val normalizedScheme = scheme.lowercase()
        val parts = Parts(
            scheme = normalizedScheme,
            user = user?.takeIf { it.isNotEmpty() },
            host = host.trim().lowercase(),
            port = port.takeIf { it > 0 } ?: defaultPort(normalizedScheme),
            path = normalize(path),
        )
        return buildString {
            append(originOf(parts))
            if (parts.path != "/") append(parts.path)
        }
    }

    private fun originOf(parts: Parts): String = buildString {
        append(parts.scheme).append("://")
        parts.user?.let { append(it).append('@') }
        append(hostPort(parts))
    }

    /** 父目录 URL；已经在根目录返回 null。 */
    fun parent(url: String): String? {
        val parts = parse(url) ?: return null
        if (parts.path == "/") return null
        val cut = parts.path.lastIndexOf('/')
        val parentPath = if (cut <= 0) "/" else parts.path.substring(0, cut)
        return originOf(parts) + (if (parentPath == "/") "" else parentPath)
    }

    /** 子项 URL：在当前目录下拼一个名字（名字保持原样）。 */
    fun join(url: String, name: String): String {
        val parts = parse(url) ?: return url.trimEnd('/') + "/" + name
        val base = originOf(parts)
        val dirPath = if (parts.path == "/") "" else parts.path
        return base + dirPath + "/" + name
    }

    /** 最后一段路径名；根目录返回主机名。 */
    fun name(url: String): String {
        val parts = parse(url) ?: return url
        if (parts.path == "/") return parts.host
        return parts.path.substringAfterLast('/')
    }
}
