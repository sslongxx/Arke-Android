package com.arke.android.ui.preview

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.webkit.WebView
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arke.android.R
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.storage.Entry
import com.arke.android.core.files.FileKind
import com.arke.android.core.prefs.PdfReaderChoice
import com.arke.android.core.storage.StorageNode
import com.arke.android.core.media.Thumbnails
import com.arke.android.core.storage.contentUri
import com.arke.android.core.files.extensionOf
import com.arke.android.core.files.fileKindOf
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.ui.preview.pdf.QingYuePdfReader
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 单个文件超过这个大小就先拒绝整页渲染（文本 / Office / 压缩包目录），避免占满内存。 */
private const val MAX_HTML_BYTES = 64L * 1024 * 1024
private const val MAX_IMAGE_SIDE = 2560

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

// ───────────────────────── 图片 ─────────────────────────

@Composable
private fun ImagePreview(entry: Entry, onSubtitle: (String) -> Unit) {
    val context = LocalContext.current
    var bitmap by remember(entry.node.key) { mutableStateOf<Bitmap?>(null) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var info by remember(entry.node.key) { mutableStateOf("") }

    LaunchedEffect(entry.node.key) {
        runCatching {
            val head = readHead(entry.node, 512 * 1024)
            val exif = withContext(Dispatchers.Default) { ArkeNative.photoInfo(head) }
            val image = Thumbnails.decode(entry.node, MAX_IMAGE_SIDE)
                ?: error("无法解码这张图片（可能格式不受支持或文件已损坏）")
            image to exif
        }.onSuccess { (image, exif) ->
            bitmap = image
            info = exif
            val size = entry.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }
            onSubtitle(listOfNotNull("${image.width} × ${image.height}", size).joinToString(" · "))
        }.onFailure { error = it.message ?: it.javaClass.simpleName }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            error != null -> MessageState("无法预览图片：$error")

            bitmap == null -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Arke.colors.signal,
            )

            else -> {
                ZoomableImage(
                    bitmap = bitmap!!,
                    modifier = Modifier.fillMaxSize(),
                )
                if (info.isNotBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xCC1C1917),
                    ) {
                        Text(
                            text = info,
                            color = Color(0xFFF5F5F4),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ZoomableImage(bitmap: Bitmap, modifier: Modifier = Modifier) {
    var scale by remember(bitmap) { mutableStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 6f)
        scale = next
        offset = if (next <= 1f) {
            Offset.Zero
        } else {
            Offset(offset.x + panChange.x, offset.y + panChange.y)
        }
    }
    Box(
        modifier = modifier
            .background(Color.Black)
            .transformable(state = transformState)
            .pointerInput(bitmap) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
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

// ───────────────────────── 视频 ─────────────────────────

@Composable
private fun VideoPreview(entry: Entry) {
    val context = LocalContext.current
    val uri = remember(entry.node.key) { entry.node.contentUri(context) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }

    if (uri == null) {
        MessageState("无法生成视频地址（仅支持本机文件与已授权的 SAF 文档）")
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    setMediaController(controller)
                    controller.setAnchorView(this)
                    setVideoURI(uri)
                    setOnPreparedListener { player ->
                        player.isLooping = false
                        controller.show(3000)
                        start()
                    }
                    setOnErrorListener { _, what, extra ->
                        error = "视频播放失败（$what/$extra）"
                        true
                    }
                }
            },
            onRelease = { view ->
                runCatching { view.stopPlayback() }
            },
        )
        error?.let { message ->
            Surface(color = Color(0xCC1C1917), shape = RoundedCornerShape(12.dp)) {
                Text(
                    text = message,
                    color = Color(0xFFF5F5F4),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

// ───────────────────────── 音频 ─────────────────────────

@Composable
private fun AudioPreview(entry: Entry, onSubtitle: (String) -> Unit) {
    val context = LocalContext.current
    val uri = remember(entry.node.key) { entry.node.contentUri(context) }

    if (uri == null) {
        MessageState("无法生成音频地址（仅支持本机文件与已授权的 SAF 文档）")
        return
    }

    var prepared by remember(uri) { mutableStateOf(false) }
    var playing by remember(uri) { mutableStateOf(false) }
    var duration by remember(uri) { mutableStateOf(0) }
    var position by remember(uri) { mutableStateOf(0) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    val c = Arke.colors

    val player = remember(uri) {
        MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            setDataSource(context, uri)
            setOnPreparedListener { mp ->
                prepared = true
                duration = mp.duration.coerceAtLeast(0)
                mp.start()
                playing = true
                onSubtitle("正在播放")
            }
            setOnCompletionListener {
                playing = false
                position = duration
                onSubtitle("播放完毕")
            }
            setOnErrorListener { _, what, extra ->
                error = "音频播放失败（$what/$extra）"
                playing = false
                true
            }
            prepareAsync()
        }
    }

    DisposableEffect(uri) {
        onDispose { runCatching { player.release() } }
    }

    LaunchedEffect(prepared, playing) {
        while (prepared && playing && error == null) {
            runCatching { position = player.currentPosition }
            delay(400)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Surface(
            shape = CircleShape,
            color = c.signalWash,
            modifier = Modifier.size(120.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = c.signal,
                    modifier = Modifier.size(56.dp),
                )
            }
        }
        Text(
            text = entry.name,
            style = MaterialTheme.typography.titleMedium,
            color = c.ink,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))

        if (error != null) {
            Text(
                text = error.orEmpty(),
                color = c.danger,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        } else {
            LinearProgressIndicator(
                progress = {
                    if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier.fillMaxWidth(),
                color = c.signal,
                trackColor = c.wash,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatDuration(position), style = MaterialTheme.typography.labelSmall, color = c.muted)
                Text(formatDuration(duration), style = MaterialTheme.typography.labelSmall, color = c.muted)
            }
            FilledIconButton(
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = c.signal,
                    contentColor = c.onSignal,
                ),
                onClick = {
                    if (!prepared) return@FilledIconButton
                    if (playing) {
                        runCatching { player.pause() }
                        playing = false
                        onSubtitle("已暂停")
                    } else {
                        runCatching {
                            if (position >= duration) player.seekTo(0)
                            player.start()
                        }
                        playing = true
                        onSubtitle("正在播放")
                    }
                },
                modifier = Modifier.size(64.dp),
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "暂停" else "播放",
                    modifier = Modifier.size(32.dp),
                )
            }
            Text(
                text = if (prepared) "点击按钮暂停或继续" else "准备中…",
                style = MaterialTheme.typography.labelSmall,
                color = c.muted,
            )
        }
    }
}

// ───────────────────────── PDF ─────────────────────────

private class PdfDocument(private val pfd: ParcelFileDescriptor, private val renderer: PdfRenderer) {
    val pageCount: Int get() = renderer.pageCount

    fun render(index: Int): Bitmap? {
        if (index !in 0 until renderer.pageCount) return null
        val page = renderer.openPage(index)
        try {
            if (page.width <= 0 || page.height <= 0) return null
            val targetWidth = 1440
            val height = maxOf(1, (targetWidth.toFloat() * page.height / page.width).toInt())
            val bitmap = Bitmap.createBitmap(targetWidth, height, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        } finally {
            page.close()
        }
    }

    fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
private fun PdfPreview(entry: Entry, onSubtitle: (String) -> Unit) {
    val context = LocalContext.current
    var doc by remember(entry.node.key) { mutableStateOf<PdfDocument?>(null) }
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var pageIndex by remember(entry.node.key) { mutableIntStateOf(0) }
    var pageBitmap by remember(entry.node.key) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(entry.node.key) {
        runCatching {
            withContext(Dispatchers.IO) {
                val cacheDir = File(context.cacheDir, "pdf-preview").apply { mkdirs() }
                val file = File(cacheDir, "current.pdf")
                entry.node.openInput()?.use { input ->
                    FileOutputStream(file).use { output -> input.copyTo(output) }
                } ?: error("无法打开文件")
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PdfDocument(pfd, PdfRenderer(pfd))
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
            }
        }.onSuccess { opened ->
            doc = opened
            onSubtitle("PDF · ${opened.pageCount} 页")
        }.onFailure { err ->
            error = if (err is SecurityException) "这个 PDF 有密码保护，暂不支持预览" else (err.message ?: err.javaClass.simpleName)
        }
    }

    DisposableEffect(entry.node.key) {
        onDispose {
            doc?.close()
            doc = null
        }
    }

    LaunchedEffect(doc, pageIndex) {
        val current = doc ?: return@LaunchedEffect
        pageBitmap = withContext(Dispatchers.IO) {
            runCatching { current.render(pageIndex) }.getOrNull()
        }
    }

    when {
        error != null -> MessageState("无法预览 PDF：$error")

        doc == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Arke.colors.signal)
        }

        else -> {
            val current = doc!!
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF2B2B2B)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bitmap = pageBitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "PDF 第 ${pageIndex + 1} 页",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                        )
                    } else {
                        CircularProgressIndicator(color = Arke.colors.signal)
                    }
                }
                val c = Arke.colors
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = { if (pageIndex > 0) pageIndex-- },
                        enabled = pageIndex > 0,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = c.ink,
                            disabledContentColor = c.disabled,
                        ),
                    ) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = null)
                        Text("上一页")
                    }
                    Text(
                        text = "${pageIndex + 1} / ${current.pageCount}",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.ink,
                    )
                    TextButton(
                        onClick = { if (pageIndex < current.pageCount - 1) pageIndex++ },
                        enabled = pageIndex < current.pageCount - 1,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = c.ink,
                            disabledContentColor = c.disabled,
                        ),
                    ) {
                        Text("下一页")
                        Icon(Icons.Filled.ChevronRight, contentDescription = null)
                    }
                }
            }
        }
    }
}

// ───────────────────────── 其他 / 公共 ─────────────────────────

@Composable
private fun UnsupportedPreview(entry: Entry) {
    val context = LocalContext.current
    val ext = remember(entry.name) { extensionOf(entry.name) }
    val message = remember(ext) {
        when (ext) {
            "doc", "xls", "ppt" -> "旧版 Office 二进制格式（.$ext）暂不支持预览。\n可以交给其他应用打开。"
            "" -> "暂不支持预览这种文件，可以交给其他应用打开。"
            else -> "暂不支持预览 .$ext 文件，可以交给其他应用打开。"
        }
    }
    MessageState(message) {
        ArkePrimaryButton(text = "用其他应用打开", onClick = { openWithOtherApp(context, entry) })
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

private fun openWithOtherApp(context: Context, entry: Entry) {
    val uri = entry.node.contentUri(context) ?: return
    val ext = extensionOf(entry.name)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "用其他应用打开")) }
}

private fun subtitleOf(context: Context, entry: Entry): String {
    val parts = buildList {
        entry.sizeBytes?.let { add(Formatter.formatShortFileSize(context, it)) }
        entry.modifiedAt?.let { add(DateFormat.getMediumDateFormat(context).format(Date(it))) }
    }
    return parts.joinToString(" · ")
}

private suspend fun readHead(node: StorageNode, limit: Int): ByteArray = withContext(Dispatchers.IO) {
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

private fun formatDuration(millis: Int): String {
    val totalSeconds = (millis.coerceAtLeast(0)) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
