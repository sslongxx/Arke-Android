package com.lx.manager.ui.browser

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lx.manager.R
import com.lx.manager.core.files.FileKind
import com.lx.manager.core.files.fileKindOf
import com.lx.manager.core.files.isImageFile
import com.lx.manager.core.files.isVideoFile
import com.lx.manager.core.media.Thumbnails
import com.lx.manager.core.prefs.ListDensity
import com.lx.manager.core.storage.Entry
import com.lx.manager.ui.icons.ArkeEntryIcon
import com.lx.manager.ui.theme.Arke
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 列表密度对应的尺寸：行内边距、图标盒、图标本身与网格最小列宽。 */
internal data class ListMetrics(
    val rowPadV: Dp,
    val rowPadH: Dp,
    val iconBox: Dp,
    val iconSize: Dp,
    val gap: Dp,
    val gridMinCell: Dp,
)

internal fun ListDensity.metrics(): ListMetrics = when (this) {
    ListDensity.COMPACT -> ListMetrics(rowPadV = 4.dp, rowPadH = 8.dp, iconBox = 36.dp, iconSize = 26.dp, gap = 6.dp, gridMinCell = 92.dp)
    ListDensity.STANDARD -> ListMetrics(rowPadV = 8.dp, rowPadH = 10.dp, iconBox = 44.dp, iconSize = 30.dp, gap = 8.dp, gridMinCell = 102.dp)
    ListDensity.COMFORTABLE -> ListMetrics(rowPadV = 11.dp, rowPadH = 10.dp, iconBox = 50.dp, iconSize = 34.dp, gap = 10.dp, gridMinCell = 112.dp)
}

@Composable
internal fun EntryList(
    entries: List<Entry>,
    selectedKeys: Set<String>,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    active: Boolean = true,
    pinnedKeys: Set<String> = emptySet(),
    onRangeSelect: (Entry) -> Unit = {},
) {
    val tokens = remember(highlightQuery) { highlightQuery?.let { highlightTokens(it) }.orEmpty() }
    val metrics = Arke.listDensity.metrics()
    val selectionActive = selectedKeys.isNotEmpty()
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
                metrics = metrics,
                selectionActive = selectionActive,
                pinned = entry.node.key in pinnedKeys,
                onSwipeSelect = { onRangeSelect(entry) },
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
    metrics: ListMetrics,
    selectionActive: Boolean,
    pinned: Boolean,
    onSwipeSelect: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = Arke.colors
    val highlightColor = c.signal
    val showThumbs = Arke.showThumbnails
    val nameText = remember(entry.name, highlightTokens, highlightColor) {
        buildHighlighted(entry.name, highlightTokens, highlightColor)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.listSelection(active) else Color.Transparent)
            .leftSwipeSelect(enabled = selectionActive, onSwipe = onSwipeSelect)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = metrics.rowPadH, vertical = metrics.rowPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(metrics.iconBox), contentAlignment = Alignment.Center) {
            if (showThumbs && canThumbnail(entry, folders = false)) {
                EntryThumb(
                    entry = entry,
                    modifier = Modifier
                        .size(metrics.iconBox - 4.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
            } else {
                ArkeEntryIcon(entry = entry, size = metrics.iconSize)
            }
        }
        Spacer(Modifier.width(metrics.gap))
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
        if (pinned) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arke_pin),
                contentDescription = "已置顶",
                tint = c.signal,
                modifier = Modifier.size(15.dp),
            )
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
    pinnedKeys: Set<String> = emptySet(),
    onRangeSelect: (Entry) -> Unit = {},
) {
    val metrics = Arke.listDensity.metrics()
    val selectionActive = selectedKeys.isNotEmpty()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = metrics.gridMinCell),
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
                selectionActive = selectionActive,
                pinned = entry.node.key in pinnedKeys,
                onSwipeSelect = { onRangeSelect(entry) },
                onClick = { onClick(entry) },
                onLongClick = { onLongClick(entry) },
            )
        }
    }
}

private data class PhotoSection(val title: String, val entries: List<Entry>)

/** 照片视图分组：置顶项单独成组排最前，其余按月分组（新月份在前，组内修改时间倒序）。 */
private fun photoSections(entries: List<Entry>, pinnedKeys: Set<String> = emptySet()): List<PhotoSection> {
    if (entries.isEmpty()) return emptyList()
    val pinned = if (pinnedKeys.isEmpty()) emptyList() else entries.filter { it.node.key in pinnedKeys }
    val rest = if (pinned.isEmpty()) entries else entries.filterNot { it.node.key in pinnedKeys }
    val format = SimpleDateFormat("yyyy年M月", Locale.getDefault())
    val sorted = rest.sortedByDescending { it.modifiedAt ?: 0L }
    val out = mutableListOf<PhotoSection>()
    if (pinned.isNotEmpty()) out += PhotoSection("收藏置顶", pinned)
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
    pinnedKeys: Set<String> = emptySet(),
    onRangeSelect: (Entry) -> Unit = {},
) {
    val c = Arke.colors
    val sections = remember(entries, pinnedKeys) { photoSections(entries, pinnedKeys) }
    val selectionActive = selectedKeys.isNotEmpty()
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
                    selectionActive = selectionActive,
                    pinned = entry.node.key in pinnedKeys,
                    onSwipeSelect = { onRangeSelect(entry) },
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
    selectionActive: Boolean = false,
    pinned: Boolean = false,
    onSwipeSelect: () -> Unit = {},
    tileAspect: Float? = null,
    fit: Boolean = false,
) {
    val c = Arke.colors
    // 照片视图（fit）始终显示照片本身，不受「显示缩略图」开关影响。
    val showThumbs = fit || Arke.showThumbnails
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.listSelection(active) else Color.Transparent)
            .leftSwipeSelect(enabled = selectionActive, onSwipe = onSwipeSelect)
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
            if (showThumbs && canThumbnail(entry, folders = true)) {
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
            if (pinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(c.overlay.copy(alpha = 0.88f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_pin),
                        contentDescription = "已置顶",
                        tint = c.signal,
                        modifier = Modifier.size(12.dp),
                    )
                }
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

/**
 * 选择状态下在某项上向左滑动：触发范围多选（从上一个选中的项到当前项）。
 * 只在水平拖动超过阈值后触发一次，不影响纵向滚动；非选择状态不挂手势。
 */
@Composable
private fun Modifier.leftSwipeSelect(enabled: Boolean, onSwipe: () -> Unit): Modifier {
    val swipe by rememberUpdatedState(onSwipe)
    if (!enabled) return this
    return pointerInput(Unit) {
        var total = 0f
        var fired = false
        detectHorizontalDragGestures(
            onDragStart = {
                total = 0f
                fired = false
            },
            onDragEnd = {
                total = 0f
                fired = false
            },
            onDragCancel = {
                total = 0f
                fired = false
            },
        ) { change, dragAmount ->
            change.consume()
            total += dragAmount
            if (!fired && total < -24.dp.toPx()) {
                fired = true
                swipe()
            }
        }
    }
}
