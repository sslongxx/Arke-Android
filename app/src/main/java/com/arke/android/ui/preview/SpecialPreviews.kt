package com.arke.android.ui.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.text.format.Formatter
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.RemoteNode
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.ui.theme.Arke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_RAW_SIDE = 2560
private const val MAX_SVG_BYTES = 8L * 1024 * 1024

/** 相机 RAW（CR2 / NEF / ARW / DNG / ORF / RW2 / RAF / CR3 等）的嵌入 JPEG 预览。 */
@Composable
internal fun RawPreview(entry: Entry, onSubtitle: (String) -> Unit) {
    val context = LocalContext.current
    val localFile = (entry.node as? LocalNode)?.file
    var bitmap by remember(entry.node.key) { mutableStateOf<Bitmap?>(null) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var info by remember(entry.node.key) { mutableStateOf("") }

    LaunchedEffect(entry.node.key) {
        // 网络位置：先取到本机缓存，再交给原生 RAW 解析
        val file = localFile ?: withContext(Dispatchers.IO) {
            (entry.node as? RemoteNode)?.let { node -> runCatching { node.cachedFile() }.getOrNull() }
        }
        if (file == null) {
            error = "RAW 预览只支持本机文件，或先下载到本机目录再打开"
            return@LaunchedEffect
        }
        runCatching {
            val pair = withContext(Dispatchers.IO) {
                val preview = ArkeNative.rawPreview(file.absolutePath)
                val meta = ArkeNative.rawInfo(file.absolutePath)
                preview to meta
            }
            val meta = pair.second
            val preview = pair.first ?: error(meta.error ?: "这个 RAW 文件里没有可显示的嵌入预览")
            val decoded = withContext(Dispatchers.Default) { decodeSampled(preview, MAX_RAW_SIDE) }
                ?: error("无法解码 RAW 内的预览图")
            val oriented = withContext(Dispatchers.Default) { rotateForOrientation(decoded, meta.orientation) }
            oriented to meta
        }.onSuccess { (image, meta) ->
            bitmap = image
            info = buildString {
                if (meta.lines.isNotEmpty()) append(meta.lines.joinToString("\n"))
                if (meta.lines.isNotEmpty()) append("\n")
                append("只读取了文件内嵌的预览图，不是 RAW 原始数据")
            }
            val size = entry.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }
            val dims = if (meta.width > 0 && meta.height > 0) "${meta.width} × ${meta.height}" else "${image.width} × ${image.height}"
            onSubtitle(listOfNotNull(dims, size).joinToString(" · "))
        }.onFailure { error = it.message ?: it.javaClass.simpleName }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            error != null -> MessageState("无法预览 RAW：$error")

            bitmap == null -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Arke.colors.signal,
            )

            else -> {
                ZoomableImage(bitmap = bitmap!!, modifier = Modifier.fillMaxSize())
                if (info.isNotBlank()) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xCC1C1917),
                    ) {
                        Text(
                            text = info,
                            color = Color(0xFFF5F5F4),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun decodeSampled(bytes: ByteArray, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

private fun rotateForOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        2 -> matrix.postScale(-1f, 1f)
        3 -> matrix.postRotate(180f)
        4 -> matrix.postScale(1f, -1f)
        5 -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        6 -> matrix.postRotate(90f)
        7 -> {
            matrix.postRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        8 -> matrix.postRotate(-90f)
        else -> return bitmap
    }
    val out = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (out !== bitmap) bitmap.recycle()
    return out
}

/** SVG 预览：把文件作为 data URL 放进静态 HTML，用关闭脚本的 WebView 渲染（支持滚动/缩放）。 */
@Composable
internal fun SvgPreview(entry: Entry, onSubtitle: (String) -> Unit) {
    val context = LocalContext.current
    var html by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.node.key) {
        runCatching {
            val size = entry.sizeBytes
            if (size != null && size > MAX_SVG_BYTES) {
                error("SVG 太大（${Formatter.formatShortFileSize(context, size)}），暂不支持预览")
                return@LaunchedEffect
            }
            val bytes = withContext(Dispatchers.IO) {
                entry.node.openInput()?.use { it.readBytes() } ?: error("无法打开文件")
            }
            if (bytes.isEmpty()) error("SVG 文件是空的")
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            html = "<!doctype html><html><head><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
                "<style>html,body{margin:0;padding:0;background:#ffffff;min-height:100%;}" +
                "body{display:flex;align-items:center;justify-content:center;}" +
                "img{max-width:100%;height:auto;display:block;}</style></head>" +
                "<body><img alt=\"SVG\" src=\"data:image/svg+xml;base64,$base64\"></body></html>"
            val sizeText = entry.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }
            onSubtitle(listOfNotNull("SVG", sizeText).joinToString(" · "))
        }.onFailure { error = it.message ?: it.javaClass.simpleName }
    }

    when {
        error != null -> MessageState("无法预览 SVG：$error")

        html == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        else -> HtmlWebView(html = html.orEmpty(), modifier = Modifier.fillMaxSize())
    }
}
