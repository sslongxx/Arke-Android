package com.arke.android.core.intent

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/** 从外部进入 Arke 的一次性请求。 */
sealed interface SystemRequest {
    /** 桌面快捷方式 / `file://` 目录：打开某个本机文件夹。 */
    data class OpenFolder(val path: String) : SystemRequest

    /** `ACTION_VIEW`：用 Arke 打开一个外部文件（`content://` 或 `file://`）。 */
    data class OpenUri(val uri: Uri) : SystemRequest

    /** `ACTION_SEND` / `ACTION_SEND_MULTIPLE`：接收分享进来的文件（可能附带纯文本）。 */
    data class Receive(val uris: List<Uri>, val text: String?) : SystemRequest
}

/** 解析启动/新到的 Intent；与 Arke 无关时返回 null。 */
object SystemIntake {
    fun parse(intent: Intent?): SystemRequest? {
        if (intent == null) return null
        return when (intent.action) {
            FolderShortcut.ACTION_OPEN_FOLDER -> {
                val path = intent.data?.getQueryParameter(FolderShortcut.PARAM_PATH)
                path?.takeIf { it.isNotBlank() }?.let { SystemRequest.OpenFolder(it) }
            }

            Intent.ACTION_VIEW ->
                intent.data?.takeIf { isExternalScheme(it) }?.let { SystemRequest.OpenUri(it) }

            Intent.ACTION_SEND -> {
                val uris = extractStreams(intent)
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                when {
                    uris.isNotEmpty() -> SystemRequest.Receive(uris, null)
                    text != null -> SystemRequest.Receive(emptyList(), text)
                    else -> null
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = extractStreams(intent)
                if (uris.isEmpty()) null else SystemRequest.Receive(uris, null)
            }

            else -> null
        }
    }

    private fun isExternalScheme(uri: Uri): Boolean =
        uri.scheme.equals("content", ignoreCase = true) || uri.scheme.equals("file", ignoreCase = true)

    /**
     * 取 `EXTRA_STREAM`（单个或列表），再合并 ClipData 里可能携带的 URI（部分应用只填 ClipData）。
     * 保持原顺序并去重。
     */
    fun extractStreams(intent: Intent): List<Uri> {
        val out = LinkedHashSet<Uri>()
        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { out += it }
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?.filterNotNull()?.let { out += it }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { out += it }
        }
        return out.toList()
    }
}
