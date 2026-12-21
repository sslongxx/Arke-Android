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
internal fun NameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initialName) }
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = confirmLabel,
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text) },
            )
        },
    ) {
        androidx.compose.material3.OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            label = { Text("名称") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun BusyDialog(busy: BusyState, onCancel: () -> Unit) {
    val c = Arke.colors
    Dialog(onDismissRequest = {}) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.overlay,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(busy.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                if (busy.progress != null) {
                    LinearProgressIndicator(
                        progress = { busy.progress.coerceIn(0f, 1f) },
                        color = c.signal,
                        trackColor = c.wash,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(
                        color = c.signal,
                        trackColor = c.wash,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = busy.detail ?: "请稍候…",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArkeTextButton(text = "取消", onClick = onCancel)
            }
        }
    }
}

@Composable
internal fun EmptyState(modifier: Modifier = Modifier) {
    val c = Arke.colors
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arke_folder),
            contentDescription = null,
            tint = c.subtle,
            modifier = Modifier.size(44.dp),
        )
        Text("这个文件夹是空的", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            text = "点右下角按钮新建文件夹，或长按项目多选后粘贴、移到回收站。",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val c = Arke.colors
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arke_info),
            contentDescription = null,
            tint = c.danger,
            modifier = Modifier.size(36.dp),
        )
        Text("读取失败", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
        ArkePrimaryButton(text = "重试", onClick = onRetry)
    }
}

@Composable
internal fun AboutDialog(nativeVersion: String, onDismiss: () -> Unit) {
    val c = Arke.colors
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "关于 Arke Android",
        buttons = {
            ArkePrimaryButton(text = "知道了", onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("版本 0.10.3（毛坯 · 存储与生命周期）", fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(
                text = nativeVersion,
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            Text(
                "0.10.3：存储与生命周期——「所有文件访问」权限被收回时自动退出受保护卷并清理失效的剪贴板与预览；标签页、路径、选中项、双栏与隐藏文件开关在应用被系统回收后自动恢复；全盘索引交给 WorkManager 后台维护；照片网格在横屏 / 折叠屏 / 平板上自适应列数。\n" +
                "0.10.2：SD 卡 / U 盘热插拔——插入时提示并自动出现在「存储位置」页；正在浏览该卷时被拔出会自动退回上一位置，正在预览该卷上的文件会关闭预览；已授权时按新卷列表重启全盘索引。\n" +
                "0.10.1：系统集成——其他应用可把文件/文本「分享」给 Arke（保存到 下载/Arke，走任务中心）；在系统「打开方式」里可选 Arke 打开文件（可预览的类型直接预览，其余保存或定位）；长按菜单可把当前文件夹固定成桌面快捷方式。\n" +
                "0.10.0：复制 / 移动 / 删除 / 压缩 / 解压交给应用级任务中心与前台服务——切后台、锁屏也能继续，通知栏显示进度并可取消；同名冲突在任意页面弹出或从通知进入处理；任务面板汇总进行中与最近任务；应用被关闭时未完成的任务下次启动会提示。加入 GitHub Actions 与 Kotlin 单元测试。\n" +
                "0.9.1：根据 Android 9 真机测试修复 PDF 阅读器退出后内存不回退（显式回收页面位图、缩小缓存预算）、目录项重复 stat、回收站路径写死包名等问题。\n" +
                    "外观：对齐原版 Arke 的配色、字体与圆角规范——frame / paper / overlay 三层底色、强调色选中淡底、彩色文件类型图标、线框界面图标与琥珀色文件夹图标。设置页可选浅色 / 深色 / 跟随系统与 10 种强调色。\n" +
                    "标签页与双栏：顶部标签页条可新建/切换/关闭，每个标签页有自己的位置栈；双栏模式下手机上下分栏、宽屏左右分栏，两栏各自独立浏览/搜索/多选，选区栏可「复制到另栏 / 移到另栏」。\n" +
                    "书签与最近：可收藏当前文件夹、一键回到最近访问的目录；顶栏标题或栏标题的定位按钮可输入路径直接跳转。\n" +
                    "搜索增强：结果与当前目录筛选会高亮命中关键词；记录最近搜索关键词；结果显示所在位置路径。\n" +
                    "文件操作：多选、新建文件夹、重命名、批量重命名、移入自建回收站、复制/移动/粘贴、分享、属性；可「撤销」，同名冲突可保留两者/覆盖/跳过；属性页可看 SHA-256 与文件夹统计。\n" +
                    "压缩包：逐层浏览目录、点内部文件先取到缓存直接预览、一键解压到同名文件夹；多选后「压缩」可打成 zip。\n" +
                    "其他预览：RAW 内嵌 JPEG 与拍摄信息；SVG 预览；Markdown/文本、Office、EPUB、图片(含缩略图/EXIF)、PDF、音视频。\n" +
                    "PDF 阅读：设置里可选「轻阅版」或「Arke 原生」；轻阅版移植自 sslongxx/qingyue（MIT）。\n" +
                    "加密压缩包输入密码、网络位置、索引覆盖 SAF 目录、文本编辑还没开始。",
                style = MaterialTheme.typography.bodySmall,
                color = c.ink,
            )
            Text(
                "Arke 内核与图标素材采用 AGPL-3.0 许可（Koimsurai/Arke）。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }
}
