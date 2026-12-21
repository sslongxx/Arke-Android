package com.arke.android.ui.preview.pdf

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import androidx.core.view.WindowCompat
import com.arke.android.R
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.SafNode
import com.arke.android.core.storage.StorageNode
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeAccent
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import com.arke.android.ui.theme.buildArkeColors
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ZOOM_STEPS = floatArrayOf(
    0.16f, 0.25f, 0.4f, 0.6f, 0.8f, 1f, 1.3f, 1.6f, 2f, 2.5f, 3.2f, 4f,
)

private fun nearestZoomStep(z: Float): Int {
    var best = 0
    var bestD = Float.MAX_VALUE
    for (i in ZOOM_STEPS.indices) {
        val d = kotlin.math.abs(ZOOM_STEPS[i] - z)
        if (d < bestD) {
            bestD = d
            best = i
        }
    }
    return best
}

private sealed interface PreparedPdf {
    class Local(val file: File) : PreparedPdf
    class Failure(val message: String) : PreparedPdf
}

/**
 * 把 SAF 文档流式复制到应用缓存再打开；同一文档（key + 大小 + 修改时间）复用已有缓存。
 *
 * 不使用提供者返回的 fd 直接交给 PdfRenderer：部分提供者（网盘、下载管理器等）在并发打开
 * （例如列表缩略图正在渲染同一文件）时只给管道，PdfRenderer 会报 "File descriptor not seekable"。
 */
private fun copyToCache(context: Context, node: StorageNode, force: Boolean = false): File {
    val dir = File(context.cacheDir, "pdf-preview").apply { mkdirs() }
    val size = node.sizeBytes ?: -1L
    val stamp = node.modifiedAt ?: -1L
    val prefix = "doc-${node.key.hashCode().toUInt().toString(16)}-"
    val target = File(dir, "$prefix${size}_$stamp.pdf")
    if (!force && target.exists() && target.length() > 0 && (size <= 0 || target.length() == size)) {
        return target
    }
    dir.listFiles()?.forEach { f ->
        if (f.name.startsWith(prefix) && f != target) runCatching { f.delete() }
    }
    // 临时文件带随机后缀：同一文档可能被并发准备（被取消的旧任务与当前任务），不能互相覆盖
    val tmp = File.createTempFile("doc-", ".part", dir)
    var copied = 0L
    node.openInput()?.use { input ->
        FileOutputStream(tmp).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                copied += n
            }
        }
    } ?: error("无法读取文件")
    if (copied <= 0L) {
        runCatching { tmp.delete() }
        error("文件内容为空")
    }
    if (target.exists()) runCatching { target.delete() }
    if (!tmp.renameTo(target)) {
        tmp.delete()
        error("无法写入缓存文件")
    }
    return target
}

private fun preparePdf(context: Context, node: StorageNode): PreparedPdf = runCatching {
    when (node) {
        // 本地真实文件直接打开，PdfRenderer 拿到的永远是 seekable 的常规文件
        is LocalNode -> PreparedPdf.Local(node.file)
        // SAF 文档一律先复制到缓存再打开；提供者偶尔被缩略图占用时稍等重试
        is SafNode -> {
            var lastError: Throwable? = null
            var copied: File? = null
            for (attempt in 0 until 3) {
                val result = runCatching { copyToCache(context, node) }
                copied = result.getOrNull()
                if (copied != null) break
                lastError = result.exceptionOrNull()
                if (attempt < 2) runCatching { Thread.sleep(300L * (attempt + 1)) }
            }
            PreparedPdf.Local(copied ?: throw (lastError ?: IllegalStateException("无法读取文件")))
        }
    }
}.getOrElse { PreparedPdf.Failure(it.message ?: it.javaClass.simpleName) }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 轻阅版 PDF 阅读页（移植自 github.com/sslongxx/qingyue 的阅读界面，MIT 协议）。
 *
 * 连续滚动 + 双指缩放 + 页面总览 + 跳页 + 书签 + 右侧快速滚动条 + 三档夜间模式；
 * 单击内容区隐藏/显示顶栏与底部胶囊；进度（页码、倍率）按文档记住。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QingYuePdfReader(entry: Entry, onClose: () -> Unit) {
    val context = LocalContext.current
    val docKey = entry.node.key
    val prefs = remember { QingYuePdfPrefs(context) }
    val activity = remember(context) { context.findActivity() }
    val density = LocalDensity.current
    val statusTopPx = WindowInsets.statusBars.getTop(density)
    val topInsetPx = with(density) { (48.dp + 32.dp).roundToPx() } + statusTopPx

    var pdfView by remember(docKey) { mutableStateOf<QingYuePdfView?>(null) }
    var overviewView by remember { mutableStateOf<QingYuePdfOverviewView?>(null) }

    var ready by remember { mutableStateOf(false) }
    var pageCount by remember { mutableIntStateOf(0) }
    var currentPage by remember { mutableIntStateOf(0) }
    var zoomPercent by remember { mutableIntStateOf(100) }
    var zoomStep by remember { mutableIntStateOf(5) }
    var quickSeeking by remember { mutableStateOf(false) }
    var zoomLocked by remember { mutableStateOf(false) }
    var preparing by remember(docKey) { mutableStateOf(true) }
    var fallbackTried by remember(docKey) { mutableStateOf(false) }
    var openedFor by remember(docKey) { mutableStateOf<QingYuePdfView?>(null) }
    val scope = rememberCoroutineScope()

    var barsVisible by remember { mutableStateOf(true) }
    var showMore by remember { mutableStateOf(false) }
    var showOverview by remember { mutableStateOf(false) }
    var jumpOpen by remember { mutableStateOf(false) }
    var bookmarkListOpen by remember { mutableStateOf(false) }
    var bookmarkNamePage by remember { mutableStateOf<Int?>(null) }
    var bookmarkDeleteMark by remember { mutableStateOf<PdfMark?>(null) }
    var marks by remember { mutableStateOf(prefs.bookmarks(docKey)) }

    var nightMode by remember { mutableIntStateOf(prefs.nightMode()) }
    var keepScreenOn by remember { mutableStateOf(prefs.keepScreenOn()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val isNight = nightMode != QingYuePdfPrefs.NIGHT_OFF
    val appTheme = Arke.colors
    val accentId = remember { AppSettings(context).accent }
    // 阅读器的夜间模式只影响 PDF 渲染；界面配色跟随 Arke 主题（应用是深色主题时直接用深色语义色，
    // 或在浅色主题下开了夜间模式时切到 Arke 深色语义色），强调色换成用户选择的 Arke 强调色。
    val palette = if (isNight && !appTheme.dark) {
        buildArkeColors(true, ArkeAccent.byId(accentId))
    } else {
        appTheme
    }
    val bgColor = palette.ground
    val barColor = palette.overlay.copy(alpha = 0.95f)
    val fgColor = palette.ink
    val fgMuted = palette.muted
    val accent = palette.signal
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.ink,
        unfocusedTextColor = palette.ink,
        focusedBorderColor = palette.signal,
        unfocusedBorderColor = palette.lineStrong,
        focusedLabelColor = palette.signal,
        unfocusedLabelColor = palette.muted,
        cursorColor = palette.signal,
        errorBorderColor = palette.danger,
        errorLabelColor = palette.danger,
    )

    fun closeOverview() {
        showOverview = false
        pdfView?.setPaused(false)
    }

    fun openOverview() {
        val v = pdfView ?: return
        if (v.pageCount() <= 0) return
        showMore = false
        v.setPaused(true)
        showOverview = true
    }

    fun toggleNight() {
        val next = (nightMode + 1) % 3
        nightMode = next
        prefs.setNightMode(next)
        pdfView?.setNightMode(next)
    }

    fun applyZoomIndex(index: Int) {
        val i = index.coerceIn(0, ZOOM_STEPS.size - 1)
        quickSeeking = true
        zoomStep = i
        val z = ZOOM_STEPS[i]
        zoomPercent = Math.round(z * 100)
        pdfView?.setZoomLevel(z)
        prefs.setZoom(docKey, z)
        quickSeeking = false
    }

    BackHandler {
        when {
            showOverview -> closeOverview()
            showMore -> showMore = false
            else -> onClose()
        }
    }

    // 常亮
    DisposableEffect(keepScreenOn, activity) {
        val window = activity?.window
        if (window != null) {
            if (keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            if (window != null) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // 状态栏图标深浅跟随夜间模式
    DisposableEffect(nightMode, palette.dark, activity) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (controller != null) {
            controller.isAppearanceLightStatusBars = !palette.dark
            controller.isAppearanceLightNavigationBars = !palette.dark
        }
        onDispose {}
    }

    Box(modifier = Modifier.fillMaxSize().background(bgColor)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                QingYuePdfView(ctx).apply {
                    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                    setMemoryClass(am?.memoryClass ?: 128)
                    setNightMode(nightMode)
                    setBackdropColor(palette.ground.toArgb())
                    setPdfListener(object : QingYuePdfView.PdfListener {
                        override fun onReady(count: Int) {
                            ready = true
                            errorMessage = null
                            preparing = false
                            pageCount = count
                            val savedZoom = prefs.zoom(docKey)
                            if (savedZoom > 0.1f) setZoomLevel(savedZoom)
                            val savedPage = prefs.lastPage(docKey)
                            if (savedPage in 1 until count) jumpToPage(savedPage)
                            currentPage = currentPage()
                            zoomPercent = Math.round(currentZoom() * 100)
                            zoomStep = nearestZoomStep(currentZoom())
                        }

                        override fun onPageChanged(page0: Int, count: Int) {
                            currentPage = page0
                            if (ready && docKey.isNotEmpty()) prefs.setLastPage(docKey, page0)
                        }

                        override fun onError(message: String) {
                            val view = pdfView
                            val retryable = entry.node is SafNode && !fallbackTried &&
                                !message.contains("密码") && !message.contains("没有页面")
                            if (retryable && view != null) {
                                // SAF 缓存副本可能不完整或已过期：强制重新复制一次再试
                                fallbackTried = true
                                preparing = true
                                scope.launch {
                                    val copied = withContext(Dispatchers.IO) {
                                        runCatching { copyToCache(context, entry.node, force = true) }.getOrNull()
                                    }
                                    preparing = false
                                    if (copied != null) {
                                        errorMessage = null
                                        view.openFile(copied)
                                    } else {
                                        errorMessage = message
                                    }
                                }
                            } else {
                                errorMessage = message
                            }
                        }
                    })
                    setZoomListener { z ->
                        zoomPercent = Math.round(z * 100)
                        prefs.setZoom(docKey, z)
                        if (!quickSeeking) zoomStep = nearestZoomStep(z)
                    }
                    setListener(object : PdfZoomScrollView.Listener {
                        override fun onScrollProgress(fraction: Float) {}

                        override fun onTap() {
                            if (showMore) {
                                showMore = false
                            } else if (!showOverview) {
                                barsVisible = !barsVisible
                            }
                        }
                    })
                    pdfView = this
                }
            },
            update = { view ->
                view.setTopInset(topInsetPx)
                view.setFastBarInset(topInsetPx)
                view.setBackdropColor(palette.ground.toArgb())
                if (view.nightModeValue() != nightMode) view.setNightMode(nightMode)
            },
            onRelease = { view ->
                view.close()
                if (pdfView === view) pdfView = null
            },
        )

        // 打开文档：本机路径直接打开；SAF 优先用可 seek 的 fd，拿不到时复制到缓存
        LaunchedEffect(docKey, pdfView) {
            val view = pdfView ?: return@LaunchedEffect
            // pdfView 从 null 变成视图时 LaunchedEffect 会重启一次：同一视图只打开一次，
            // 否则第二次 resetDocument 会关掉第一次的 fd，使第一次的 PdfRenderer 报
            // "File descriptor not seekable"。
            if (openedFor === view) return@LaunchedEffect
            errorMessage = null
            preparing = true
            fallbackTried = false
            val prepared = withContext(Dispatchers.IO) { preparePdf(context, entry.node) }
            preparing = false
            if (openedFor === view) return@LaunchedEffect
            openedFor = view
            when (prepared) {
                is PreparedPdf.Local -> view.openFile(prepared.file)
                is PreparedPdf.Failure -> errorMessage = prepared.message
            }
        }

        if (errorMessage != null) {
            Box(
                modifier = Modifier.fillMaxSize().background(bgColor),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(32.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_info),
                        contentDescription = null,
                        tint = fgMuted,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "无法打开 PDF：${errorMessage.orEmpty()}",
                        color = fgColor,
                        textAlign = TextAlign.Center,
                    )
                    ArkeTextButton(text = "返回", onClick = onClose)
                }
            }
        }

        if (preparing && errorMessage == null && !ready) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "正在准备文档…",
                        color = fgMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // ───── 顶栏悬浮胶囊 ─────
        if (barsVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 0.dp)
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(20.dp),
                color = barColor,
                border = BorderStroke(1.dp, palette.line),
                shadowElevation = 3.dp,
                tonalElevation = 0.dp,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_arrow_left),
                            contentDescription = "返回",
                            tint = fgColor,
                        )
                    }
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = fgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { openOverview() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_view_grid),
                            contentDescription = "页面总览",
                            tint = fgMuted,
                        )
                    }
                    IconButton(onClick = { toggleNight() }) {
                        val icon = when (nightMode) {
                            QingYuePdfPrefs.NIGHT_INVERT -> Icons.Filled.DarkMode
                            QingYuePdfPrefs.NIGHT_DIM -> Icons.Filled.Contrast
                            else -> Icons.Filled.LightMode
                        }
                        Icon(icon, contentDescription = "夜间模式", tint = fgMuted)
                    }
                    IconButton(onClick = { showMore = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_more),
                            contentDescription = "更多",
                            tint = fgMuted,
                        )
                    }
                }
            }
        }

        // ───── 底部调节胶囊（倍率 + 页码） ─────
        if (barsVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                shape = RoundedCornerShape(20.dp),
                color = barColor,
                border = BorderStroke(1.dp, palette.line),
                shadowElevation = 3.dp,
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .height(46.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ZoomStepButton(
                        icon = Icons.Filled.Remove,
                        contentDescription = "缩小",
                        enabled = zoomStep > 0,
                        tint = fgColor,
                        onClick = { applyZoomIndex(zoomStep - 1) },
                    )
                    ZoomTrack(
                        index = zoomStep,
                        steps = ZOOM_STEPS.size,
                        accent = accent,
                        trackColor = palette.ink.copy(alpha = 0.12f),
                        ringColor = palette.overlay,
                        onIndexChange = ::applyZoomIndex,
                    )
                    ZoomStepButton(
                        icon = Icons.Filled.Add,
                        contentDescription = "放大",
                        enabled = zoomStep < ZOOM_STEPS.size - 1,
                        tint = fgColor,
                        onClick = { applyZoomIndex(zoomStep + 1) },
                    )
                    Text(
                        text = "$zoomPercent%",
                        color = fgColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.width(44.dp),
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .width(1.dp)
                            .height(18.dp)
                            .background(palette.line),
                    )
                    Box(
                        modifier = Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.signalWash)
                            .clickable(enabled = pageCount > 0) { jumpOpen = true }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (pageCount > 0) "${currentPage + 1} / $pageCount" else "…",
                            color = accent,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // ───── ⋯ 浮层面板 ─────
        if (showMore) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x55000000))
                    .clickable(onClick = { showMore = false }),
            ) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 60.dp, end = 12.dp)
                        .width(280.dp)
                        .clickable(enabled = true, onClick = {}),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.overlay,
                    border = BorderStroke(1.dp, palette.line),
                    shadowElevation = 8.dp,
                    tonalElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                    ) {
                        MoreRow(
                            icon = Icons.Filled.GridView,
                            label = "页面总览",
                            tint = fgColor,
                        ) {
                            showMore = false
                            openOverview()
                        }
                        MoreRow(
                            icon = Icons.Filled.SwapVert,
                            label = "跳页",
                            tint = fgColor,
                        ) {
                            showMore = false
                            if (pageCount > 0) jumpOpen = true
                        }
                        val marked = ready && PdfBookmarks.has(marks, currentPage)
                        MoreRow(
                            icon = if (marked) Icons.Filled.Bookmark else Icons.Filled.BookmarkAdd,
                            label = if (marked) "移除书签" else "添加书签",
                            tint = fgColor,
                        ) {
                            showMore = false
                            if (!ready) return@MoreRow
                            if (marked) {
                                val updated = marks.toMutableList()
                                PdfBookmarks.remove(updated, currentPage)
                                marks = updated
                                prefs.setBookmarks(docKey, updated)
                            } else {
                                bookmarkNamePage = currentPage
                            }
                        }
                        MoreRow(
                            icon = Icons.Filled.Bookmarks,
                            label = "书签列表",
                            tint = fgColor,
                        ) {
                            showMore = false
                            bookmarkListOpen = true
                        }
                        MoreRow(
                            icon = Icons.Filled.FitScreen,
                            label = "适应宽度",
                            tint = fgColor,
                            checked = kotlin.math.abs(zoomPercent / 100f - 1f) < 0.01f,
                        ) {
                            showMore = false
                            quickSeeking = true
                            zoomStep = nearestZoomStep(1f)
                            zoomPercent = 100
                            pdfView?.setZoomLevel(1f)
                            prefs.setZoom(docKey, 1f)
                            quickSeeking = false
                        }
                        MoreRow(
                            icon = Icons.Filled.LightMode,
                            label = if (keepScreenOn) "关闭常亮" else "阅读时常亮",
                            tint = fgColor,
                        ) {
                            keepScreenOn = !keepScreenOn
                            prefs.setKeepScreenOn(keepScreenOn)
                            showMore = false
                        }
                        MoreRow(
                            icon = if (zoomLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            label = if (zoomLocked) "取消锁定" else "锁定倍率",
                            tint = fgColor,
                        ) {
                            zoomLocked = !zoomLocked
                            pdfView?.setZoomLocked(zoomLocked)
                            showMore = false
                        }
                        ArkeHairline(modifier = Modifier.padding(vertical = 4.dp))
                        MoreRow(
                            icon = Icons.Filled.Close,
                            label = "关闭文档",
                            tint = palette.danger,
                        ) {
                            showMore = false
                            onClose()
                        }
                    }
                }
            }
        }

        // ───── 页面总览（盖住所有内容） ─────
        if (showOverview) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    QingYuePdfOverviewView(ctx).apply {
                        setTopInset(statusTopPx)
                        setAccent(accent.toArgb())
                        setListener(object : QingYuePdfOverviewView.Listener {
                            override fun onPickPage(page0: Int) {
                                pdfView?.jumpToPage(page0)
                                closeOverview()
                            }

                            override fun onCloseRequested() {
                                closeOverview()
                            }
                        })
                        openPanel(pdfView, nightMode != QingYuePdfPrefs.NIGHT_OFF)
                        overviewView = this
                    }
                },
                update = { view ->
                    view.setTopInset(statusTopPx)
                    view.setAccent(accent.toArgb())
                    view.setNightMode(nightMode != QingYuePdfPrefs.NIGHT_OFF)
                },
                onRelease = { view ->
                    view.closePanel()
                    if (overviewView === view) overviewView = null
                },
            )
        }

        // ───── 跳页对话框 ─────
        if (jumpOpen && pageCount > 0) {
            var input by remember { mutableStateOf((currentPage + 1).toString()) }
            var error by remember { mutableStateOf<String?>(null) }
            val submit = {
                val p = input.toIntOrNull()
                if (p == null || p < 1 || p > pageCount) {
                    error = "请输入 1 到 $pageCount 之间的页码"
                } else {
                    pdfView?.jumpToPage(p - 1)
                    jumpOpen = false
                }
            }
            ArkeDialog(
                onDismissRequest = { jumpOpen = false },
                title = "跳页",
                buttons = {
                    ArkeTextButton(text = "取消", onClick = { jumpOpen = false })
                    ArkePrimaryButton(text = "跳转", onClick = { submit() })
                },
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { text ->
                        input = text.filter { it.isDigit() }.take(6)
                        error = null
                    },
                    singleLine = true,
                    label = { Text("页码（1 – $pageCount）") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    isError = error != null,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        color = palette.danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // ───── 添加书签：命名 ─────
        bookmarkNamePage?.let { page ->
            var name by remember(page) { mutableStateOf("第 ${page + 1} 页") }
            ArkeDialog(
                onDismissRequest = { bookmarkNamePage = null },
                title = "添加书签",
                buttons = {
                    ArkeTextButton(text = "取消", onClick = { bookmarkNamePage = null })
                    ArkePrimaryButton(
                        text = "确定",
                        onClick = {
                            val finalName = name.trim().ifEmpty { "第 ${page + 1} 页" }
                            val updated = marks.toMutableList()
                            PdfBookmarks.add(updated, page, finalName)
                            marks = updated
                            prefs.setBookmarks(docKey, updated)
                            bookmarkNamePage = null
                        },
                    )
                },
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("书签名称") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // ───── 书签列表 ─────
        if (bookmarkListOpen) {
            ArkeDialog(
                onDismissRequest = { bookmarkListOpen = false },
                title = "书签列表",
                buttons = {
                    ArkeTextButton(text = "关闭", onClick = { bookmarkListOpen = false })
                },
            ) {
                if (marks.isEmpty()) {
                    Text(
                        text = "还没有书签。在「更多」里可以为当前页添加书签。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted,
                    )
                } else {
                    marks.forEachIndexed { index, mark ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .combinedClickable(
                                    onClick = {
                                        pdfView?.jumpToPage(mark.page)
                                        bookmarkListOpen = false
                                    },
                                    onLongClick = { bookmarkDeleteMark = mark },
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${mark.page + 1}",
                                fontWeight = FontWeight.SemiBold,
                                color = palette.signal,
                                modifier = Modifier.width(42.dp),
                            )
                            Text(
                                text = mark.name.ifEmpty { "第 ${mark.page + 1} 页" },
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { bookmarkDeleteMark = mark }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arke_trash),
                                    contentDescription = "删除书签",
                                    tint = palette.muted,
                                )
                            }
                        }
                        if (index < marks.lastIndex) ArkeHairline()
                    }
                }
            }
        }

        // ───── 删除书签确认 ─────
        bookmarkDeleteMark?.let { mark ->
            val markName = mark.name.ifEmpty { "第 ${mark.page + 1} 页" }
            ArkeDialog(
                onDismissRequest = { bookmarkDeleteMark = null },
                title = "删除书签",
                subtitle = "确定删除「$markName」吗？",
                buttons = {
                    ArkeTextButton(text = "取消", onClick = { bookmarkDeleteMark = null })
                    ArkePrimaryButton(
                        text = "删除",
                        danger = true,
                        onClick = {
                            val updated = marks.toMutableList()
                            PdfBookmarks.remove(updated, mark.page)
                            marks = updated
                            prefs.setBookmarks(docKey, updated)
                            bookmarkDeleteMark = null
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun MoreRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    checked: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (checked) {
            Text(
                text = "当前",
                color = Arke.colors.signal,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}


@Composable
private fun ZoomStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.28f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 细轨道倍率滑块：轨道 4dp、强调色进度、圆形滑块，无刻度圆点；点按或拖动都会吸附到最近的倍率档位。 */
@Composable
private fun ZoomTrack(
    index: Int,
    steps: Int,
    accent: Color,
    trackColor: Color,
    ringColor: Color,
    onIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val last = (steps - 1).coerceAtLeast(1)
    val fraction = (index.toFloat() / last).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val endPad = with(density) { 9.dp.toPx() }
    var widthPx by remember { mutableIntStateOf(0) }
    fun pick(x: Float): Int {
        if (widthPx <= 0) return index
        val span = (widthPx - endPad * 2).coerceAtLeast(1f)
        val f = ((x - endPad) / span).coerceIn(0f, 1f)
        return (f * last).roundToInt()
    }
    Box(
        modifier = modifier
            .width(104.dp)
            .height(36.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(steps, widthPx) {
                detectTapGestures { offset -> onIndexChange(pick(offset.x)) }
            }
            .pointerInput(steps, widthPx) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> onIndexChange(pick(offset.x)) },
                ) { change, _ ->
                    change.consume()
                    onIndexChange(pick(change.position.x))
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val left = endPad
            val right = size.width - endPad
            val trackH = 4.dp.toPx()
            val radius = trackH / 2f
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, cy - radius),
                size = Size(right - left, trackH),
                cornerRadius = CornerRadius(radius, radius),
            )
            val knobX = left + (right - left) * fraction
            if (knobX > left + 0.5f) {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(left, cy - radius),
                    size = Size(knobX - left, trackH),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
            drawCircle(color = ringColor, radius = 7.5.dp.toPx(), center = Offset(knobX, cy))
            drawCircle(color = accent, radius = 5.5.dp.toPx(), center = Offset(knobX, cy))
        }
    }
}
