package com.arke.android.ui.preview

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.webkit.WebView
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arke.android.R
import com.arke.android.core.files.FileKind
import com.arke.android.core.files.extensionOf
import com.arke.android.core.files.fileKindOf
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.prefs.PdfReaderChoice
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.StorageNode
import com.arke.android.core.storage.contentUri
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.ui.preview.pdf.QingYuePdfReader
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkePrimaryButton
import java.io.ByteArrayOutputStream
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 单个文件超过这个大小就先拒绝整页渲染（文本 / Office / 压缩包目录），避免占满内存。 */
private const val MAX_HTML_BYTES = 64L * 1024 * 1024

/**
 * 预览页：按扩展名分派到对应的预览方式。
 * 文本 / Office / 压缩包目录：Rust 内核产出 HTML → WebView；
 * 图片：Android 采样解码 + EXIF 摘要（`arke-formats::exif`）→ 可缩放查看；
 * EPUB：`arke-formats::epub` 取封面；
 * 视频 / 音频：系统 VideoView / MediaPlayer；PDF：系统 PdfRenderer。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    entry: Entry,
    onClose: () -> Unit,
    onEdit: ((Entry) -> Unit)? = null,
) {
    val context = LocalContext.current
    val kind = remember(entry.node.key) { fileKindOf(entry.name) }
    val settings = remember(entry.node.key) { AppSettings(context) }
    if (kind == FileKind.PDF && settings.pdfReader == PdfReaderChoice.QINGYUE) {
        QingYuePdfReader(entry = entry, onClose = onClose)
        return
    }
    if (kind == FileKind.ARCHIVE) {
        ArchiveScreen(entry = entry, onClose = onClose)
        return
    }
    var subtitle by remember(entry.node.key) { mutableStateOf(subtitleOf(context, entry)) }

    BackHandler(onBack = onClose)
    val c = Arke.colors

    Scaffold(
        containerColor = c.ground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.ground,
                    titleContentColor = c.ink,
                    navigationIconContentColor = c.ink,
                ),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_arrow_left),
                            contentDescription = "返回",
                            tint = c.ink,
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = c.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (kind == FileKind.TEXT && onEdit != null) {
                        TextButton(onClick = { onEdit(entry) }) {
                            Text(
                                text = "编辑",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.signal,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (kind) {
                FileKind.TEXT -> HtmlPreview(
                    entry = entry,
                    render = { name, bytes -> ArkeNative.previewMarkdown(name, bytes) },
                )

                FileKind.OFFICE -> HtmlPreview(
                    entry = entry,
                    render = { name, bytes -> ArkeNative.previewOffice(name, bytes) },
                )

                FileKind.IMAGE -> ImagePreview(
                    entry = entry,
                    onSubtitle = { subtitle = it },
                )

                FileKind.RAW -> RawPreview(
                    entry = entry,
                    onSubtitle = { subtitle = it },
                )

                FileKind.SVG -> SvgPreview(
                    entry = entry,
                    onSubtitle = { subtitle = it },
                )

                FileKind.EPUB -> EpubPreview(
                    entry = entry,
                    onSubtitle = { subtitle = it },
                )

                FileKind.VIDEO -> VideoPreview(entry = entry)

                FileKind.AUDIO -> AudioPreview(
                    entry = entry,
                    onSubtitle = { subtitle = it },
                )

                FileKind.PDF -> PdfPreview(
                    entry = entry,
                    onSubtitle = { subtitle = it },
                )

                FileKind.ARCHIVE -> ArchiveScreen(entry = entry, onClose = onClose)

                FileKind.UNKNOWN -> UnsupportedPreview(entry = entry)
            }
        }
    }
}

// ───────────────────────── 文本 / Office / 压缩包（HTML） ─────────────────────────

@Composable
private fun HtmlPreview(entry: Entry, render: (String, ByteArray) -> String) {
    val context = LocalContext.current
    var html by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.node.key) {
        runCatching {
            val size = entry.sizeBytes
            if (size != null && size > MAX_HTML_BYTES) {
                error("文件太大（${Formatter.formatShortFileSize(context, size)}），暂不支持整页预览")
                return@LaunchedEffect
            }
            val bytes = withContext(Dispatchers.IO) {
                entry.node.openInput()?.use { it.readBytes() } ?: error("无法打开文件")
            }
            withContext(Dispatchers.Default) { render(entry.name, bytes) }
        }.onSuccess { html = it }
            .onFailure { error = it.message ?: it.javaClass.simpleName }
    }

    when {
        error != null -> MessageState("预览失败：$error")
        html == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Arke.colors.signal)
        }

        else -> HtmlWebView(html = html.orEmpty(), modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun HtmlWebView(html: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                // 预览页只渲染本地生成的静态 HTML：关掉脚本与文件访问。
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.loadWithOverviewMode = true
                isVerticalScrollBarEnabled = false
            }
        },
        update = { webView ->
            webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        },
    )
}

// ───────────────────────── EPUB ─────────────────────────

@Composable
private fun EpubPreview(entry: Entry, onSubtitle: (String) -> Unit) {
    var cover by remember(entry.node.key) { mutableStateOf<Bitmap?>(null) }
    var done by remember(entry.node.key) { mutableStateOf(false) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.node.key) {
        runCatching {
            val bytes = withContext(Dispatchers.IO) {
                entry.node.openInput()?.use { it.readBytes() } ?: error("无法打开文件")
            }
            val coverBytes = withContext(Dispatchers.Default) { ArkeNative.epubCover(bytes) }
            coverBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }.onSuccess { image ->
            cover = image
            onSubtitle(if (image != null) "EPUB 封面" else "EPUB")
        }.onFailure { error = it.message ?: it.javaClass.simpleName }
        done = true
    }

    when {
        !done -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Arke.colors.signal)
        }

        error != null -> MessageState("读取 EPUB 失败：$error")

        cover == null -> MessageState("没有找到这本书的封面图\n\n正文阅读后续接入")

        else -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            ZoomableImage(bitmap = cover!!, modifier = Modifier.fillMaxSize())
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp),
                shape = RoundedCornerShape(12.dp),
                color = Color(0xCC1C1917),
            ) {
                Text(
                    text = "EPUB 封面预览 · 正文阅读后续接入",
                    color = Color(0xFFF5F5F4),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// ───────────────────────── 其他 / 公共 ─────────────────────────

@Composable
private fun UnsupportedPreview(entry: Entry) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = remember(entry.name) { extensionOf(entry.name) }
    val message = remember(ext) {
        when (ext) {
            "doc", "xls", "ppt" -> "旧版 Office 二进制格式（.$ext）暂不支持预览。\n可以交给其他应用打开。"
            "" -> "暂不支持预览这种文件，可以交给其他应用打开。"
            else -> "暂不支持预览 .$ext 文件，可以交给其他应用打开。"
        }
    }
    MessageState(message) {
        ArkePrimaryButton(text = "用其他应用打开", onClick = {
            scope.launch {
                // 网络位置要先取缓存副本，放到 IO 线程
                val uri = withContext(Dispatchers.IO) { entry.node.contentUri(context) } ?: return@launch
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { context.startActivity(Intent.createChooser(intent, "用其他应用打开")) }
            }
        })
    }
}

@Composable
internal fun MessageState(message: String, action: (@Composable () -> Unit)? = null) {
    val c = Arke.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arke_info),
            contentDescription = null,
            tint = c.subtle,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

private fun subtitleOf(context: Context, entry: Entry): String {
    val parts = buildList {
        entry.sizeBytes?.let { add(Formatter.formatShortFileSize(context, it)) }
        entry.modifiedAt?.let { add(DateFormat.getMediumDateFormat(context).format(Date(it))) }
    }
    return parts.joinToString(" · ")
}

internal suspend fun readHead(node: StorageNode, limit: Int): ByteArray = withContext(Dispatchers.IO) {
    node.openInput()?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (total < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size, limit - total))
            if (read < 0) break
            out.write(buffer, 0, read)
            total += read
        }
        out.toByteArray()
    } ?: ByteArray(0)
}
