package com.arke.android.ui.preview

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.core.media.Thumbnails
import com.arke.android.core.storage.Entry
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.ui.theme.Arke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 图片预览解码时的最长边：避免大图整张进内存。 */
private const val MAX_IMAGE_SIDE = 2560

// ───────────────────────── 图片 ─────────────────────────

@Composable
internal fun ImagePreview(entry: Entry, onSubtitle: (String) -> Unit) {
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
