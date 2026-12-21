package com.arke.android.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.arke.android.core.storage.Entry
import com.arke.android.ui.theme.Arke
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
internal fun PdfPreview(entry: Entry, onSubtitle: (String) -> Unit) {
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
