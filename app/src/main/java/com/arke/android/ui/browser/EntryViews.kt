package com.arke.android.ui.browser

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.arke.android.core.storage.AllFilesAccess
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.storage.Entry
import com.arke.android.core.files.FileKind
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.prefs.PdfReaderChoice
import com.arke.android.core.storage.SafNode
import com.arke.android.core.files.SortColumn
import com.arke.android.core.storage.StorageNode
import com.arke.android.core.media.Thumbnails
import com.arke.android.core.prefs.ViewMode
import com.arke.android.core.files.fileKindOf
import com.arke.android.core.files.isImageFile
import com.arke.android.core.files.isVideoFile
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskStatus
import com.arke.android.R
import com.arke.android.ui.icons.ArkeEntryIcon
import com.arke.android.ui.tasks.TaskStrip
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeCard
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun EntryList(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    active: Boolean = true,
) {
    val tokens = remember(highlightQuery) { highlightQuery?.let { highlightTokens(it) }.orEmpty() }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
    ) {
        itemsIndexed(entries, key = { index, entry -> "${entry.name}#$index" }) { _, entry ->
            EntryRow(
                entry = entry,
                selected = entry.node.key in selectedKeys,
                active = active,
                highlightTokens = tokens,
                onClick = { onClick(entry) },
                onLongClick = { onLongClick(entry) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: Entry,
    selected: Boolean,
    active: Boolean,
    highlightTokens: List<String>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = Arke.colors
    val highlightColor = c.signal
    val nameText = remember(entry.name, highlightTokens, highlightColor) {
        buildHighlighted(entry.name, highlightTokens, highlightColor)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.listSelection(active) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (canThumbnail(entry, folders = false)) {
                EntryThumb(
                    entry = entry,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
            } else {
                ArkeEntryIcon(entry = entry, size = 30.dp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = nameText,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            (entry.subtitle ?: entrySubtitle(entry))?.let { subtitle ->
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arke_check),
                contentDescription = "已选中",
                tint = c.signal,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 该条目能否生成缩略图：图片、视频、PDF，以及网格里的文件夹（内部图片拼图）。 */
internal fun canThumbnail(entry: Entry, folders: Boolean): Boolean = when {
    entry.isDirectory -> folders
    isImageFile(entry.name) || isVideoFile(entry.name) -> true
    fileKindOf(entry.name) == FileKind.PDF -> true
    else -> false
}

@Composable
internal fun EntryGrid(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    active: Boolean,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 102.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        gridItemsIndexed(entries, key = { index, entry -> "${entry.node.key}#$index" }) { _, entry ->
            GridTile(
                entry = entry,
                selected = entry.node.key in selectedKeys,
                active = active,
                onClick = { onClick(entry) },
                onLongClick = { onLongClick(entry) },
            )
        }
    }
}

private data class PhotoSection(val title: String, val entries: List<Entry>)

/** 照片视图按月分组：新月份在前，组内保持修改时间倒序。 */
private fun photoSections(entries: List<Entry>): List<PhotoSection> {
    if (entries.isEmpty()) return emptyList()
    val format = SimpleDateFormat("yyyy年M月", Locale.getDefault())
    val sorted = entries.sortedByDescending { it.modifiedAt ?: 0L }
    val out = mutableListOf<PhotoSection>()
    var index = 0
    while (index < sorted.size) {
        val anchor = sorted[index].modifiedAt ?: 0L
        val start = Calendar.getInstance().apply { timeInMillis = anchor }
        val group = mutableListOf<Entry>()
        var next = index
        while (next < sorted.size) {
            val time = sorted[next].modifiedAt ?: 0L
            val cal = Calendar.getInstance().apply { timeInMillis = time }
            if (cal.get(Calendar.YEAR) != start.get(Calendar.YEAR) ||
                cal.get(Calendar.MONTH) != start.get(Calendar.MONTH)
            ) break
            group += sorted[next]
            next++
        }
        val title = if (anchor > 0L) format.format(Date(anchor)) else "更早"
        out += PhotoSection(title, group)
        index = next
    }
    return out
}

@Composable
internal fun PhotoGrid(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    active: Boolean,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    val sections = remember(entries) { photoSections(entries) }
    LazyVerticalStaggeredGrid(
        // 手机竖屏仍是 2 列；横屏 / 折叠屏展开 / 平板按宽度自动加列
        columns = StaggeredGridCells.Adaptive(minSize = 150.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            item(
                key = "header:$sectionIndex:${section.title}",
                span = StaggeredGridItemSpan.FullLine,
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = c.ink,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${section.entries.size} 项",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = c.muted,
                    )
                }
            }
            staggeredItems(
                items = section.entries,
                key = { "${it.node.key}#${it.name}" },
            ) { entry ->
                val ratio by produceState(
                    initialValue = Thumbnails.peekAspectRatio(entry.node) ?: 1f,
                    key1 = entry.node.key,
                    key2 = entry.sizeBytes,
                ) {
                    if (!entry.isDirectory) {
                        Thumbnails.aspectRatio(entry.node)?.let { value = it }
                    }
                }
                GridTile(
                    entry = entry,
                    selected = entry.node.key in selectedKeys,
                    active = active,
                    onClick = { onClick(entry) },
                    onLongClick = { onLongClick(entry) },
                    tileAspect = ratio,
                    fit = true,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridTile(
    entry: Entry,
    selected: Boolean,
    active: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    tileAspect: Float? = null,
    fit: Boolean = false,
) {
    val c = Arke.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.listSelection(active) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(tileAspect ?: 1f)
                .clip(RoundedCornerShape(if (tileAspect != null) 4.dp else 6.dp))
                .background(if (selected) c.signalWash else c.wash),
            contentAlignment = Alignment.Center,
        ) {
            if (canThumbnail(entry, folders = true)) {
                EntryThumb(
                    entry = entry,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                    folders = true,
                    large = true,
                    iconSize = 46.dp,
                )
            } else {
                ArkeEntryIcon(
                    entry = entry,
                    size = if (tileAspect != null) 44.dp else 46.dp,
                    large = true,
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(c.signal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_check),
                        contentDescription = "已选中",
                        tint = c.onSignal,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        if (tileAspect == null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
internal fun EntryThumb(
    entry: Entry,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    folders: Boolean = false,
    large: Boolean = false,
    iconSize: Dp = 30.dp,
) {
    val bitmap by produceState(
        initialValue = Thumbnails.peek(entry.node),
        key1 = entry.node.key,
        key2 = "${entry.sizeBytes}:${entry.modifiedAt}",
    ) {
        if (value == null && canThumbnail(entry, folders)) {
            value = Thumbnails.loadThumbnail(entry.node, targetPx = 256)
        }
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ArkeEntryIcon(entry = entry, size = iconSize, large = large)
        }
    }
}



@Composable
internal fun entrySubtitle(entry: Entry): String? {
    val context = LocalContext.current
    if (entry.isDirectory) return null
    return remember(entry) {
        val parts = buildList {
            entry.sizeBytes?.let { add(Formatter.formatShortFileSize(context, it)) }
            entry.modifiedAt?.let {
                add(DateFormat.getMediumDateFormat(context).format(Date(it)))
            }
        }
        parts.joinToString(" · ").takeIf { it.isNotEmpty() }
    }
}
