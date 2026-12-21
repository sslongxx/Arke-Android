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
internal fun SelectionBar(
    singleSelected: Boolean,
    dualMode: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onCopyOther: () -> Unit,
    onMoveOther: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
) {
    val c = Arke.colors
    Surface(color = c.ground) {
        Column {
            ArkeHairline()
            val base = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp)
            if (dualMode) {
                Row(modifier = base.horizontalScroll(rememberScrollState())) {
                    SelectionAction("复制", R.drawable.ic_arke_copy, onClick = onCopy, modifier = Modifier.width(72.dp))
                    SelectionAction("移动", R.drawable.ic_arke_cut, onClick = onMove, modifier = Modifier.width(72.dp))
                    SelectionAction("复制到另栏", R.drawable.ic_arke_copy, onClick = onCopyOther, modifier = Modifier.width(88.dp))
                    SelectionAction("移到另栏", R.drawable.ic_arke_cut, onClick = onMoveOther, modifier = Modifier.width(88.dp))
                    SelectionAction("重命名", R.drawable.ic_arke_rename, onClick = onRename, modifier = Modifier.width(72.dp))
                    SelectionAction("删除", R.drawable.ic_arke_trash, danger = true, onClick = onDelete, modifier = Modifier.width(72.dp))
                    SelectionAction("分享", R.drawable.ic_arke_open_with, onClick = onShare, modifier = Modifier.width(72.dp))
                    SelectionAction("压缩", R.drawable.ic_arke_zip, onClick = onCompress, modifier = Modifier.width(72.dp))
                    SelectionAction("属性", R.drawable.ic_arke_info, enabled = singleSelected, onClick = onProperties, modifier = Modifier.width(72.dp))
                }
            } else {
                Row(modifier = base) {
                    SelectionAction("复制", R.drawable.ic_arke_copy, onClick = onCopy, modifier = Modifier.weight(1f))
                    SelectionAction("移动", R.drawable.ic_arke_cut, onClick = onMove, modifier = Modifier.weight(1f))
                    SelectionAction("重命名", R.drawable.ic_arke_rename, onClick = onRename, modifier = Modifier.weight(1f))
                    SelectionAction("删除", R.drawable.ic_arke_trash, danger = true, onClick = onDelete, modifier = Modifier.weight(1f))
                    SelectionAction("分享", R.drawable.ic_arke_open_with, onClick = onShare, modifier = Modifier.weight(1f))
                    SelectionAction("压缩", R.drawable.ic_arke_zip, onClick = onCompress, modifier = Modifier.weight(1f))
                    SelectionAction("属性", R.drawable.ic_arke_info, enabled = singleSelected, onClick = onProperties, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(
    label: String,
    icon: Int,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Arke.colors
    val tint = when {
        !enabled -> c.disabled
        danger -> c.danger
        else -> c.ink
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
internal fun ClipboardBar(
    clipboard: Clipboard,
    canPaste: Boolean,
    onPaste: () -> Unit,
    onClear: () -> Unit,
) {
    val c = Arke.colors
    Surface(color = c.overlay) {
        Column {
            ArkeHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_paste),
                    contentDescription = null,
                    tint = c.signal,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (clipboard.move) "待移动 ${clipboard.entries.size} 项" else "已复制 ${clipboard.entries.size} 项",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArkeTextButton(text = "粘贴到此", onClick = onPaste, enabled = canPaste)
                IconButton(onClick = onClear) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_close),
                        contentDescription = "清空剪贴板",
                        tint = c.muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
