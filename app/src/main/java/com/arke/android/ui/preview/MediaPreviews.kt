package com.arke.android.ui.preview

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.StorageNode
import com.arke.android.core.storage.contentUri
import com.arke.android.ui.theme.Arke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 解析媒体地址：本机 / SAF 立刻完成，网络位置要先取缓存副本，所以放到 IO 线程。
 * 返回 (是否解析完成, content:// 地址)。
 */
@Composable
private fun rememberNodeUri(node: StorageNode, context: Context): Pair<Boolean, Uri?> {
    var ready by remember(node.key) { mutableStateOf(false) }
    var uri by remember(node.key) { mutableStateOf<Uri?>(null) }
    LaunchedEffect(node.key) {
        uri = withContext(Dispatchers.IO) { runCatching { node.contentUri(context) }.getOrNull() }
        ready = true
    }
    return ready to uri
}

// ───────────────────────── 视频 ─────────────────────────

@Composable
internal fun VideoPreview(entry: Entry) {
    val context = LocalContext.current
    val (ready, uri) = rememberNodeUri(entry.node, context)
    var error by remember(entry.node.key) { mutableStateOf<String?>(null) }

    if (!ready) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Arke.colors.signal)
        }
        return
    }
    if (uri == null) {
        MessageState("无法生成视频地址（仅支持本机文件、已授权的 SAF 文档与网络位置）")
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
internal fun AudioPreview(entry: Entry, onSubtitle: (String) -> Unit) {
    val context = LocalContext.current
    val (ready, uri) = rememberNodeUri(entry.node, context)

    if (!ready) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Arke.colors.signal)
        }
        return
    }
    if (uri == null) {
        MessageState("无法生成音频地址（仅支持本机文件、已授权的 SAF 文档与网络位置）")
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

private fun formatDuration(millis: Int): String {
    val totalSeconds = (millis.coerceAtLeast(0)) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
