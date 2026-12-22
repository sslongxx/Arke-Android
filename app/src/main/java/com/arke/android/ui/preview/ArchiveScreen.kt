package com.arke.android.ui.preview

import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.files.ArchiveChild
import com.arke.android.core.files.FileNames
import com.arke.android.core.files.archiveChildren
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.RemoteNode
import com.arke.android.core.storage.StorageNode
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskOperations
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.nativebridge.NativeArchiveListing
import com.arke.android.nativebridge.NativeExtractOne
import com.arke.android.ui.icons.ArkeNameIcon
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val ARCHIVE_MAX_ITEMS = 20_000
private const val MAX_SAF_ARCHIVE_BYTES = 64L * 1024 * 1024
private const val MAX_INNER_PREVIEW_BYTES = 128L * 1024 * 1024

/** 等待用户输入的密码：确认后执行 [onConfirm]，取消只关闭对话框。 */
private data class PasswordRequest(
    val message: String?,
    val initial: String,
    val onConfirm: (String) -> Unit,
)

private suspend fun extractInnerFile(
    archiveFile: File,
    child: ArchiveChild,
    password: String?,
    context: android.content.Context,
): Pair<NativeExtractOne, File> {
    val dir = File(context.cacheDir, "archive-preview/${UUID.randomUUID()}").apply { mkdirs() }
    val result = withContext(Dispatchers.IO) {
        ArkeNative.archiveExtractOne(
            archivePath = archiveFile.absolutePath,
            entryPath = child.path,
            destDir = dir.absolutePath,
            password = if (child.encrypted) password else null,
        )
    }
    return result to dir
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchiveScreen(entry: Entry, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val localFile = remember(entry.node.key) { (entry.node as? LocalNode)?.file }
    val remoteNode = remember(entry.node.key) { entry.node as? RemoteNode }

    var safFile by remember(entry.node.key) { mutableStateOf<File?>(null) }
    var remoteFile by remember(entry.node.key) { mutableStateOf<File?>(null) }
    var loading by remember(entry.node.key) { mutableStateOf(true) }
    var listing by remember(entry.node.key) { mutableStateOf<NativeArchiveListing?>(null) }
    var currentPath by remember(entry.node.key) { mutableStateOf("") }
    var password by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var passwordDialog by remember { mutableStateOf<PasswordRequest?>(null) }
    var previewEntry by remember { mutableStateOf<Entry?>(null) }
    var tempDir by remember { mutableStateOf<File?>(null) }
    var innerBusy by remember { mutableStateOf<String?>(null) }
    var busyText by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var rowMenuPath by remember { mutableStateOf<String?>(null) }
    var newFolderDialog by remember { mutableStateOf(false) }
    var renameChild by remember { mutableStateOf<ArchiveChild?>(null) }
    var deleteChild by remember { mutableStateOf<ArchiveChild?>(null) }
    var folderPicker by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { tempDir?.deleteRecursively() }
            runCatching { safFile?.parentFile?.deleteRecursively() }
        }
    }

    fun promptPassword(message: String?, initial: String, onConfirm: (String) -> Unit) {
        passwordDialog = PasswordRequest(message, initial, onConfirm)
    }

    suspend fun loadListing(pwd: String?) {
        loading = true
        var createdSaf: File? = null
        var fetchedRemote: File? = null
        val result = withContext(Dispatchers.IO) {
            val local = localFile
            val remote = remoteNode
            if (local != null) {
                ArkeNative.archiveEntriesPath(local.absolutePath, ARCHIVE_MAX_ITEMS, pwd)
            } else if (remote != null) {
                // 网络位置上的压缩包：先取到本机缓存（按修改时间 / 大小复用）再列目录
                val cached = runCatching { remote.cachedFile() }.getOrNull()
                if (cached == null) {
                    NativeArchiveListing(error = "无法下载远程压缩包到本机缓存", errorCode = "other")
                } else {
                    fetchedRemote = cached
                    ArkeNative.archiveEntriesPath(cached.absolutePath, ARCHIVE_MAX_ITEMS, pwd)
                }
            } else {
                val size = entry.sizeBytes
                if (size != null && size > MAX_SAF_ARCHIVE_BYTES) {
                    NativeArchiveListing(
                        error = "SAF 压缩包超过 64 MB，请先复制到本机目录再浏览",
                        errorCode = "other",
                    )
                } else {
                    // 边读边写到缓存文件，不把整个压缩包读进内存（SAF 回来的是字节流，最大 64 MB）。
                    val dir = File(context.cacheDir, "archive-saf/${UUID.randomUUID()}").apply { mkdirs() }
                    val file = File(dir, FileNames.safeReceiveName(entry.name, "archive.bin"))
                    val copied = runCatching {
                        val input = entry.node.openInput() ?: error("无法打开文件")
                        input.use { src ->
                            file.outputStream().buffered(256 * 1024).use { dst ->
                                val buffer = ByteArray(256 * 1024)
                                while (true) {
                                    val read = src.read(buffer)
                                    if (read < 0) break
                                    dst.write(buffer, 0, read)
                                }
                            }
                        }
                    }
                    if (copied.isFailure) {
                        dir.deleteRecursively()
                        NativeArchiveListing(error = "无法复制压缩包到缓存：${copied.exceptionOrNull()?.message ?: "读取失败"}", errorCode = "other")
                    } else {
                        createdSaf = file
                        ArkeNative.archiveEntriesPath(file.absolutePath, ARCHIVE_MAX_ITEMS, pwd)
                    }
                }
            }
        }
        if (createdSaf != null) {
            safFile?.parentFile?.deleteRecursively()
            safFile = createdSaf
        }
        if (fetchedRemote != null) remoteFile = fetchedRemote
        listing = result
        loading = false
        if (result.ok) {
            password = pwd
        } else if (result.errorCode == "encrypted" || result.errorCode == "wrong_password") {
            val wrong = result.errorCode == "wrong_password"
            promptPassword(
                message = if (wrong) "密码不正确，请重试" else result.error,
                initial = if (wrong) "" else pwd.orEmpty(),
            ) { next -> scope.launch { loadListing(next) } }
        }
    }

    LaunchedEffect(entry.node.key) { loadListing(null) }

    fun currentArchiveFile(): File? = localFile ?: remoteFile ?: safFile

    fun startExtractNow(destParent: StorageNode?, pwd: String?) {
        if (localFile == null) {
            val message = if (remoteNode != null) {
                "远程压缩包暂不支持直接解压，请先下载到本机目录"
            } else {
                "SAF 压缩包请先复制到本机目录再解压"
            }
            scope.launch { snackbar.showSnackbar(message) }
            return
        }
        TaskManager.get(context).submit(TaskOperations.extract(entry, destParent, pwd))
        scope.launch { snackbar.showSnackbar("已开始解压，进度见通知或「任务」") }
    }

    fun startExtract(destParent: StorageNode?) {
        val current = listing
        if (current != null && current.encrypted) {
            if (!current.passwordSupported) {
                scope.launch { snackbar.showSnackbar("这个压缩包的内容已加密，当前格式暂不支持输入密码") }
                return
            }
            promptPassword("这个压缩包有加密内容，请输入密码", password.orEmpty()) { next ->
                password = next
                startExtractNow(destParent, next)
            }
            return
        }
        startExtractNow(destParent, null)
    }

    fun openChild(child: ArchiveChild, pwd: String? = password) {
        if (child.isDir) {
            currentPath = child.path.trimEnd('/') + "/"
            return
        }
        val archiveFile = currentArchiveFile()
        if (archiveFile == null) {
            scope.launch { snackbar.showSnackbar("无法打开压缩包") }
            return
        }
        if (child.size > MAX_INNER_PREVIEW_BYTES) {
            val size = Formatter.formatShortFileSize(context, child.size)
            scope.launch { snackbar.showSnackbar("「${child.name}」太大（$size），请先解压后再打开") }
            return
        }
        val current = listing
        if (child.encrypted && current != null && !current.passwordSupported) {
            scope.launch { snackbar.showSnackbar("这个文件已加密，当前格式暂不支持输入密码") }
            return
        }
        if (child.encrypted && pwd == null) {
            promptPassword("这个文件已加密，请输入压缩包密码", "") { next ->
                scope.launch { openChild(child, next) }
            }
            return
        }
        scope.launch {
            innerBusy = child.name
            val (result, dir) = extractInnerFile(archiveFile, child, pwd, context)
            innerBusy = null
            val filePath = result.file
            if (!result.ok || filePath == null) {
                runCatching { dir.deleteRecursively() }
                if (result.errorCode == "wrong_password" || result.errorCode == "encrypted") {
                    password = null
                    val wrong = result.errorCode == "wrong_password"
                    promptPassword(if (wrong) "密码不正确，请重试" else "这个文件已加密，请输入压缩包密码", "") { next ->
                        scope.launch { openChild(child, next) }
                    }
                } else {
                    snackbar.showSnackbar("无法打开「${child.name}」：${result.error ?: "未知错误"}")
                }
            } else {
                if (pwd != null) password = pwd
                runCatching { tempDir?.deleteRecursively() }
                tempDir = dir
                previewEntry = Entry(LocalNode(File(filePath)))
            }
        }
    }

    fun runChange(opsJson: String, successMessage: String, pwd: String? = password) {
        val file = localFile
        if (file == null) {
            val message = if (remoteNode != null) {
                "远程压缩包暂不支持直接修改，请先下载到本机目录"
            } else {
                "SAF 压缩包请先复制到本机目录再修改"
            }
            scope.launch { snackbar.showSnackbar(message) }
            return
        }
        if (busyText != null) return
        busyText = "正在更新压缩包…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ArkeNative.archiveChange(file.absolutePath, opsJson, pwd)
            }
            busyText = null
            if (result.ok) {
                password = pwd
                snackbar.showSnackbar(successMessage)
                loadListing(pwd)
            } else if (result.errorCode == "encrypted" || result.errorCode == "wrong_password") {
                promptPassword(
                    if (result.errorCode == "wrong_password") "密码不正确，请重试" else result.error,
                    "",
                ) { next -> runChange(opsJson, successMessage, next) }
            } else {
                snackbar.showSnackbar(result.error ?: "修改压缩包失败")
            }
        }
    }

    fun addFilesFromUris(uris: List<Uri>) {
        val file = localFile
        if (file == null) {
            val message = if (remoteNode != null) {
                "远程压缩包暂不支持直接修改，请先下载到本机目录"
            } else {
                "SAF 压缩包请先复制到本机目录再修改"
            }
            scope.launch { snackbar.showSnackbar(message) }
            return
        }
        if (busyText != null) return
        busyText = "正在添加文件…"
        val prefix = currentPath
        scope.launch {
            val addDir = File(context.cacheDir, "archive-add/${UUID.randomUUID()}").apply { mkdirs() }
            var failure: String? = null
            val ops = JSONArray()
            var prepared = 0
            withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val seen = mutableSetOf<String>()
                for ((index, uri) in uris.withIndex()) {
                    val display = queryDisplayName(context, uri)
                        ?: uri.lastPathSegment?.substringAfterLast('/')
                        ?: "文件-${index + 1}"
                    val safe = FileNames.safeReceiveName(display, "文件-${index + 1}")
                    if (!seen.add(safe)) {
                        failure = "选中的文件里有同名项「$safe」，请分批添加或先改名"
                        break
                    }
                    val temp = File(addDir, "item-$index.bin")
                    val copied = runCatching {
                        val input = resolver.openInputStream(uri) ?: error("无法读取所选文件")
                        input.use { src -> temp.outputStream().use { dst -> src.copyTo(dst) } }
                    }
                    if (copied.isFailure) {
                        failure = "读取「$safe」失败：${copied.exceptionOrNull()?.message ?: "未知错误"}"
                        break
                    }
                    ops.put(
                        JSONObject()
                            .put("op", "add")
                            .put("from", temp.absolutePath)
                            .put("to", prefix + safe)
                            .put("clash", "fail"),
                    )
                    prepared++
                }
            }
            if (failure != null || prepared == 0) {
                addDir.deleteRecursively()
                busyText = null
                snackbar.showSnackbar(failure ?: "没有选择文件")
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                ArkeNative.archiveChange(file.absolutePath, ops.toString(), password)
            }
            addDir.deleteRecursively()
            busyText = null
            if (result.ok) {
                snackbar.showSnackbar("已添加 ${result.files} 个文件")
                loadListing(password)
            } else if (result.errorCode == "encrypted" || result.errorCode == "wrong_password") {
                promptPassword(
                    if (result.errorCode == "wrong_password") "密码不正确，请重试" else result.error,
                    "",
                ) { next ->
                    password = next
                    addFilesFromUris(uris)
                }
            } else {
                snackbar.showSnackbar(result.error ?: "添加文件失败")
            }
        }
    }

    val addFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (!uris.isNullOrEmpty()) addFilesFromUris(uris) }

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

    BackHandler { if (!goUp()) onClose() }

    val currentListing = listing
    val editable = localFile != null && currentListing?.changeable == true
    val children = remember(currentListing, currentPath) {
        if (currentListing != null && currentListing.ok) {
            archiveChildren(currentListing.items, currentPath)
        } else {
            emptyList()
        }
    }
    val subtitle = when {
        currentPath.isNotEmpty() -> "压缩包内：/${currentPath.trimEnd('/')}"
        currentListing != null && currentListing.ok -> buildString {
            append(currentListing.kindLabel)
            append(" · ${currentListing.files} 个文件")
            if (currentListing.dirs > 0) append(" · ${currentListing.dirs} 个文件夹")
            append(" · 解压后约 ${Formatter.formatShortFileSize(context, currentListing.size)}")
            if (currentListing.encrypted) append(" · 已加密")
            if (editable) append(" · 可编辑")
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
                        onClick = { startExtract(null) },
                        enabled = currentListing?.ok == true,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arke_more),
                                contentDescription = "更多",
                                tint = c.ink,
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("解压到…") },
                                enabled = currentListing?.ok == true && localFile != null,
                                onClick = {
                                    menuOpen = false
                                    folderPicker = true
                                },
                            )
                            if (editable) {
                                DropdownMenuItem(
                                    text = { Text("新建文件夹") },
                                    onClick = {
                                        menuOpen = false
                                        newFolderDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("添加文件…") },
                                    onClick = {
                                        menuOpen = false
                                        addFilePicker.launch(arrayOf("*/*"))
                                    },
                                )
                            } else if (localFile != null && currentListing?.ok == true && currentListing.changeError != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = currentListing.changeError ?: "",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    },
                                    enabled = false,
                                    onClick = {},
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("刷新") },
                                onClick = {
                                    menuOpen = false
                                    scope.launch { loadListing(password) }
                                },
                            )
                        }
                    }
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
                    if (currentListing?.errorCode == "encrypted" || currentListing?.errorCode == "wrong_password") {
                        Spacer(Modifier.size(2.dp))
                        ArkePrimaryButton(
                            text = "输入密码",
                            onClick = {
                                promptPassword(currentListing?.error, "") { next ->
                                    scope.launch { loadListing(next) }
                                }
                            },
                        )
                    }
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
                    if (editable) {
                        ArkeTextButton(text = "添加文件", onClick = { addFilePicker.launch(arrayOf("*/*")) })
                    }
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
                            ArchiveChildRow(
                                child = child,
                                editable = editable,
                                menuExpanded = rowMenuPath == child.path,
                                onClick = { openChild(child) },
                                onMenuOpen = { rowMenuPath = child.path },
                                onMenuDismiss = { if (rowMenuPath == child.path) rowMenuPath = null },
                                onRename = {
                                    rowMenuPath = null
                                    renameChild = child
                                },
                                onDelete = {
                                    rowMenuPath = null
                                    deleteChild = child
                                },
                            )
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

    busyText?.let { text ->
        ArkeDialog(
            onDismissRequest = {},
            title = text,
            buttons = {},
        ) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = c.signal,
                trackColor = c.wash,
            )
            Text(
                text = "修改过程中会重写整个 zip，请稍候…",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }

    passwordDialog?.let { request ->
        ArchivePasswordDialog(
            message = request.message,
            initial = request.initial,
            onDismiss = { passwordDialog = null },
            onConfirm = { text ->
                passwordDialog = null
                request.onConfirm(text)
            },
        )
    }

    if (newFolderDialog) {
        ArchiveTextDialog(
            title = "新建文件夹",
            label = "文件夹名称",
            initial = "",
            confirmLabel = "新建",
            onDismiss = { newFolderDialog = false },
            onConfirm = { name ->
                if (name.contains('/') || name.contains('\\') || name == "." || name == "..") {
                    scope.launch { snackbar.showSnackbar("名称不能包含 / 或 \\，也不能是 . 或 ..") }
                } else {
                    newFolderDialog = false
                    val path = currentPath + name
                    val ops = JSONArray()
                        .put(JSONObject().put("op", "mkdir").put("path", path))
                        .toString()
                    runChange(ops, "已新建文件夹「$name」")
                }
            },
        )
    }

    renameChild?.let { child ->
        ArchiveTextDialog(
            title = "重命名",
            label = "新名称",
            initial = child.name,
            confirmLabel = "重命名",
            onDismiss = { renameChild = null },
            onConfirm = { newName ->
                if (newName.contains('/') || newName.contains('\\') || newName == "." || newName == "..") {
                    scope.launch { snackbar.showSnackbar("名称不能包含 / 或 \\，也不能是 . 或 ..") }
                } else {
                    renameChild = null
                    val parentPrefix = child.path.substringBeforeLast('/', "")
                        .let { if (it.isEmpty()) "" else "$it/" }
                    val to = parentPrefix + newName
                    if (to != child.path) {
                        val ops = JSONArray()
                            .put(
                                JSONObject()
                                    .put("op", "move")
                                    .put("from", child.path)
                                    .put("to", to)
                                    .put("clash", "fail"),
                            )
                            .toString()
                        runChange(ops, "已重命名为「$newName」")
                    }
                }
            },
        )
    }

    deleteChild?.let { child ->
        ArchiveConfirmDialog(
            title = "删除「${child.name}」",
            message = if (child.isDir) {
                "会删除这个文件夹及其中的全部内容，删除后无法恢复。"
            } else {
                "会从压缩包里删除这个文件，删除后无法恢复。"
            },
            confirmLabel = "删除",
            danger = true,
            onDismiss = { deleteChild = null },
            onConfirm = {
                deleteChild = null
                val ops = JSONArray()
                    .put(JSONObject().put("op", "delete").put("path", child.path))
                    .toString()
                runChange(ops, "已删除「${child.name}」")
            },
        )
    }

    if (folderPicker) {
        ArchiveFolderPickerDialog(
            initialDir = localFile?.parentFile ?: File("/storage/emulated/0"),
            archiveDir = localFile?.parentFile,
            onDismiss = { folderPicker = false },
            onPick = { dir -> startExtract(LocalNode(dir)) },
        )
    }
}

@Composable
private fun ArchiveChildRow(
    child: ArchiveChild,
    editable: Boolean,
    menuExpanded: Boolean,
    onClick: () -> Unit,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val c = Arke.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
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
        if (editable) {
            Box {
                IconButton(onClick = onMenuOpen, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arke_more),
                        contentDescription = "更多操作",
                        tint = c.muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = onMenuDismiss) {
                    DropdownMenuItem(text = { Text("重命名") }, onClick = onRename)
                    DropdownMenuItem(text = { Text("删除") }, onClick = onDelete)
                }
            }
        }
    }
}
