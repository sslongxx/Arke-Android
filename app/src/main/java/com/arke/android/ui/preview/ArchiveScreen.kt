package com.arke.android.ui.preview

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.Entry
import com.arke.android.core.LocalNode
import com.arke.android.core.NodeIo
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.nativebridge.NativeArchiveListing
import com.arke.android.nativebridge.NativeExtractStatus
import com.arke.android.ui.icons.ArkeNameIcon
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ARCHIVE_MAX_ITEMS = 20_000
private const val MAX_SAF_ARCHIVE_BYTES = 64L * 1024 * 1024
private const val MAX_INNER_PREVIEW_BYTES = 128L * 1024 * 1024

/** 压缩包内当前层级的一项。 */
private data class ArchiveChild(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
)

private data class ExtractJob(
    val destName: String,
    val destPath: String,
    val status: NativeExtractStatus? = null,
    val cancelling: Boolean = false,
)

private fun archiveChildren(listing: NativeArchiveListing, prefix: String): List<ArchiveChild> {
    val map = LinkedHashMap<String, ArchiveChild>()
    for (item in listing.items) {
        if (prefix.isNotEmpty() && !item.path.startsWith(prefix)) continue
        val rest = item.path.removePrefix(prefix)
        if (rest.isEmpty()) continue
        val slash = rest.indexOf('/')
        if (slash < 0) {
            if (!item.isDir) {
                map[rest] = ArchiveChild(name = rest, path = item.path, isDir = false, size = item.size)
            } else {
                map.putIfAbsent(rest, ArchiveChild(name = rest, path = item.path, isDir = true, size = 0))
            }
        } else {
            val dirName = rest.substring(0, slash)
            val dirPath = prefix + dirName
            map.putIfAbsent(dirName, ArchiveChild(name = dirName, path = dirPath, isDir = true, size = 0))
        }
    }
    return map.values.sortedWith(
        compareBy<ArchiveChild> { if (it.isDir) 0 else 1 }
            .thenBy { it.name.lowercase() },
    )
}

private fun archiveFolderName(fileName: String): String {
    val lower = fileName.lowercase()
    val suffixes = listOf(
        ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".tbz",
        ".txz", ".tzst", ".zip", ".7z", ".rar", ".tar",
    )
    val cut = suffixes.firstOrNull { lower.endsWith(it) }
    val stem = if (cut != null) fileName.dropLast(cut.length) else fileName.substringBeforeLast('.', fileName)
    return stem.trim('.', ' ').ifBlank { "解压结果" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchiveScreen(entry: Entry, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var loading by remember(entry.node.key) { mutableStateOf(true) }
    var listing by remember(entry.node.key) { mutableStateOf<NativeArchiveListing?>(null) }
    var currentPath by remember(entry.node.key) { mutableStateOf("") }
    var job by remember { mutableStateOf<ExtractJob?>(null) }
    var previewEntry by remember { mutableStateOf<Entry?>(null) }
    var tempDir by remember { mutableStateOf<File?>(null) }
    var innerBusy by remember { mutableStateOf<String?>(null) }
    val localFile = (entry.node as? LocalNode)?.file

    DisposableEffect(Unit) {
        onDispose {
            runCatching { tempDir?.deleteRecursively() }
        }
    }

    LaunchedEffect(entry.node.key) {
        loading = true
        val result = withContext(Dispatchers.IO) {
            if (localFile != null) {
                ArkeNative.archiveEntriesPath(localFile.absolutePath, ARCHIVE_MAX_ITEMS)
            } else {
                val size = entry.sizeBytes
                if (size != null && size > MAX_SAF_ARCHIVE_BYTES) {
                    NativeArchiveListing(error = "SAF 压缩包超过 64 MB，请先复制到本机目录再浏览")
                } else {
                    val bytes = entry.node.openInput()?.use { it.readBytes() }
                    if (bytes == null) {
                        NativeArchiveListing(error = "无法打开文件")
                    } else {
                        ArkeNative.archiveEntriesBytes(entry.name, bytes, ARCHIVE_MAX_ITEMS)
                    }
                }
            }
        }
        listing = result
        loading = false
    }

    // 解压进度轮询
    LaunchedEffect(job?.destPath) {
        if (job == null) return@LaunchedEffect
        val destPath = job?.destPath ?: return@LaunchedEffect
        while (isActive) {
            delay(180)
            val status = withContext(Dispatchers.IO) { ArkeNative.archiveExtractStatus() } ?: break
            val current = job ?: break
            if (current.destPath != destPath) break
            if (status.finished) {
                job = null
                val message = when {
                    status.error != null -> "解压失败：${status.error}"
                    status.cancelled -> "已取消解压（已解压的 ${status.files} 个文件保留在「${current.destName}」）"
                    else -> buildString {
                        append("已解压 ${status.files} 个文件到「${current.destName}」")
                        if (status.skippedExisting > 0) append("，跳过已存在 ${status.skippedExisting} 项")
                        if (status.skippedUnsafe > 0) append("，跳过不安全/不支持 ${status.skippedUnsafe} 项")
                    }
                }
                scope.launch { snackbar.showSnackbar(message) }
                break
            }
            job = current.copy(status = status)
        }
    }

    // 内嵌预览（压缩包内的文件取到缓存后交给预览页）
    previewEntry?.let { inner ->
        PreviewScreen(
            entry = inner,
            onClose = {
                previewEntry = null
                runCatching { tempDir?.deleteRecursively() }
                tempDir = null
            },
        )
        return
    }

    fun goUp(): Boolean {
        if (currentPath.isEmpty()) return false
        currentPath = currentPath.trimEnd('/').substringBeforeLast('/', "")
        if (currentPath.isNotEmpty()) currentPath += "/"
        return true
    }

    fun openChild(child: ArchiveChild) {
        if (child.isDir) {
            currentPath = child.path.trimEnd('/') + "/"
            return
        }
        if (localFile == null) {
            scope.launch { snackbar.showSnackbar("SAF 压缩包暂不支持直接预览内部文件，请先解压或复制到本机目录") }
            return
        }
        if (child.size > MAX_INNER_PREVIEW_BYTES) {
            val size = Formatter.formatShortFileSize(context, child.size)
            scope.launch { snackbar.showSnackbar("「${child.name}」太大（$size），请先解压后再打开") }
            return
        }
        scope.launch {
            innerBusy = child.name
            val dir = File(context.cacheDir, "archive-preview/${UUID.randomUUID()}").apply { mkdirs() }
            val result = withContext(Dispatchers.IO) {
                ArkeNative.archiveExtractOne(localFile.absolutePath, child.path, dir.absolutePath)
            }
            innerBusy = null
            val filePath = result.file
            if (!result.ok || filePath == null) {
                dir.deleteRecursively()
                snackbar.showSnackbar("无法打开「${child.name}」：${result.error ?: "未知错误"}")
            } else {
                tempDir?.deleteRecursively()
                tempDir = dir
                previewEntry = Entry(LocalNode(File(filePath)))
            }
        }
    }

    fun startExtract() {
        if (localFile == null) {
            scope.launch { snackbar.showSnackbar("SAF 压缩包请先复制到本机目录再解压") }
            return
        }
        val parent = entry.node.parent()
        if (parent == null) {
            scope.launch { snackbar.showSnackbar("找不到压缩包所在文件夹") }
            return
        }
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val folderName = NodeIo.uniqueName(parent, archiveFolderName(entry.name))
                    val destNode = parent.createDirectory(folderName)
                    val destFile = (destNode as? LocalNode)?.file
                    if (destFile == null) {
                        runCatching { destNode.delete() }
                        Triple(folderName, null, "只能解压到本机文件夹")
                    } else {
                        val start = ArkeNative.archiveExtractStart(localFile.absolutePath, destFile.absolutePath)
                        if (start.ok) {
                            Triple(folderName, destFile.absolutePath, null)
                        } else {
                            runCatching { destNode.delete() }
                            Triple(folderName, null, start.error ?: "无法开始解压")
                        }
                    }
                } catch (t: Throwable) {
                    Triple("", null, t.message ?: t.javaClass.simpleName)
                }
            }
            val (folderName, destPath, error) = outcome
            if (destPath == null) {
                snackbar.showSnackbar("无法开始解压：${error ?: "未知错误"}")
            } else {
                job = ExtractJob(destName = folderName, destPath = destPath)
            }
        }
    }

    BackHandler { if (!goUp()) onClose() }

    val currentListing = listing
    val children = remember(currentListing, currentPath) {
        if (currentListing != null && currentListing.ok) archiveChildren(currentListing, currentPath) else emptyList()
    }
    val subtitle = when {
        currentPath.isNotEmpty() -> "压缩包内：/${currentPath.trimEnd('/')}"
        currentListing != null && currentListing.ok -> buildString {
            append(currentListing.kindLabel)
            append(" · ${currentListing.files} 个文件")
            if (currentListing.dirs > 0) append(" · ${currentListing.dirs} 个文件夹")
            append(" · 解压后约 ${Formatter.formatShortFileSize(context, currentListing.size)}")
            if (!currentListing.complete) append("（条目未读全）")
        }

        else -> "压缩包"
    }

    val c = Arke.colors
    Scaffold(
        containerColor = c.ground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.ground,
                    titleContentColor = c.ink,
                    navigationIconContentColor = c.ink,
                    actionIconContentColor = c.ink,
                ),
                navigationIcon = {
                    IconButton(onClick = { if (!goUp()) onClose() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_arrow_left),
                            contentDescription = if (currentPath.isEmpty()) "返回" else "上一级",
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
                    ArkeTextButton(
                        text = "解压",
                        onClick = { startExtract() },
                        enabled = currentListing?.ok == true && localFile != null && job == null,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 4.dp, vertical = 3.dp),
        ) {
            when {
                loading -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = c.signal,
                )

                currentListing == null || !currentListing.ok -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_info),
                        contentDescription = null,
                        tint = c.danger,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "无法浏览压缩包",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.ink,
                    )
                    Text(
                        text = currentListing?.error ?: "未知错误",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                    )
                }

                children.isEmpty() -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_folder),
                        contentDescription = null,
                        tint = c.subtle,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = if (currentPath.isEmpty()) "这个压缩包是空的" else "这个文件夹在压缩包里是空的",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.ink,
                    )
                }

                else -> Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(12.dp),
                    color = c.paper,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    ) {
                        items(children, key = { it.path }) { child ->
                            ArchiveChildRow(child = child, onClick = { openChild(child) })
                        }
                        if (!currentListing.complete || currentListing.items.size >= ARCHIVE_MAX_ITEMS) {
                            item {
                                Text(
                                    text = "压缩包条目很多，只列出了前 ${ARCHIVE_MAX_ITEMS} 项；解压后可查看完整内容。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.muted,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    innerBusy?.let { name ->
        ArkeDialog(
            onDismissRequest = {},
            title = "正在从压缩包取出文件",
            buttons = {},
        ) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = c.signal,
                trackColor = c.wash,
            )
            Text(
                text = "「$name」",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    job?.let { current ->
        val status = current.status
        val done = status?.done ?: 0L
        val total = status?.total ?: 0L
        ArkeDialog(
            onDismissRequest = {},
            title = "正在解压到「${current.destName}」",
            buttons = {
                ArkeTextButton(
                    text = if (current.cancelling) "正在取消…" else "取消",
                    onClick = {
                        ArkeNative.archiveExtractCancel()
                        job = current.copy(cancelling = true)
                    },
                    enabled = !current.cancelling,
                )
            },
        ) {
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = c.signal,
                    trackColor = c.wash,
                )
                Text(
                    text = "${Formatter.formatShortFileSize(context, done)} / " +
                        "${Formatter.formatShortFileSize(context, total)} · 已写出 ${status?.files ?: 0} 个文件",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Default,
                    color = c.muted,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = c.signal,
                    trackColor = c.wash,
                )
                Text(
                    text = "正在读取压缩包… 已写出 ${status?.files ?: 0} 个文件",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            }
        }
    }
}

@Composable
private fun ArchiveChildRow(child: ArchiveChild, onClick: () -> Unit) {
    val context = LocalContext.current
    val c = Arke.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            ArkeNameIcon(
                name = child.name,
                isDirectory = child.isDir,
                size = 30.dp,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = child.name,
            style = MaterialTheme.typography.bodyLarge,
            color = c.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!child.isDir) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = Formatter.formatShortFileSize(context, child.size),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }
}
