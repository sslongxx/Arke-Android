package com.arke.android.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.arke.android.R
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.files.TextCodec
import com.arke.android.core.files.TextDecode
import com.arke.android.core.files.TextEncoding
import com.arke.android.core.files.TextMatch
import com.arke.android.core.files.TextSearch
import com.arke.android.core.files.TextFileStore
import com.arke.android.core.storage.Entry
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeSecondaryButton
import com.arke.android.ui.theme.ArkeTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 编辑器一次最多打开多大的文件：再大就读进内存 + EditText 都会明显拖慢界面。 */
private const val MAX_EDIT_BYTES = 4 * 1024 * 1024

private sealed interface EditorPhase {
    data object Loading : EditorPhase
    data class Ready(val text: String, val readOnly: Boolean) : EditorPhase
    data class Failed(val message: String) : EditorPhase
}

private data class LoadedText(
    val text: String,
    val encoding: TextEncoding,
    val bom: Boolean,
    val readOnly: Boolean,
)

/**
 * 文本 / 代码编辑页：读取文件 → 识别编码 → EditText（行号 + 语法高亮）→ 就地保存。
 * 进入时自动识别编码，顶栏可切换保存编码；有未保存修改时返回会先询问。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    entry: Entry,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val c = Arke.colors
    val palette = remember(c) { editorPalette(c) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val controller = remember(entry.node.key) { EditorController() }
    val settings = remember { AppSettings(context) }

    var phase by remember(entry.node.key) { mutableStateOf<EditorPhase>(EditorPhase.Loading) }
    var encoding by remember(entry.node.key) { mutableStateOf(TextEncoding.UTF_8) }
    var bom by remember(entry.node.key) { mutableStateOf(false) }
    var originalEncoding by remember(entry.node.key) { mutableStateOf(TextEncoding.UTF_8) }
    var originalBom by remember(entry.node.key) { mutableStateOf(false) }
    var textEdited by remember(entry.node.key) { mutableStateOf(false) }
    var saving by remember(entry.node.key) { mutableStateOf(false) }
    var cursorLine by remember(entry.node.key) { mutableStateOf(1) }
    var cursorColumn by remember(entry.node.key) { mutableStateOf(1) }
    var showEncodingMenu by remember { mutableStateOf(false) }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var canUndo by remember(entry.node.key) { mutableStateOf(false) }
    var canRedo by remember(entry.node.key) { mutableStateOf(false) }
    var showFind by remember(entry.node.key) { mutableStateOf(false) }
    var findQuery by remember(entry.node.key) { mutableStateOf("") }
    var replaceQuery by remember(entry.node.key) { mutableStateOf("") }
    var caseSensitive by remember(entry.node.key) { mutableStateOf(true) }
    var regex by remember(entry.node.key) { mutableStateOf(false) }
    var wrapLines by remember(entry.node.key) { mutableStateOf(settings.editorWrapLines) }
    var matches by remember(entry.node.key) { mutableStateOf<List<TextMatch>>(emptyList()) }
    var findError by remember(entry.node.key) { mutableStateOf<String?>(null) }
    var matchIndex by remember(entry.node.key) { mutableStateOf(0) }
    var textVersion by remember(entry.node.key) { mutableStateOf(0) }
    // 只有查询词 / 大小写变化、重新打开面板、或点了替换之后才主动跳到命中，
    // 面板开着时在正文里继续打字不能被查找结果把光标抢走。
    var pendingJump by remember(entry.node.key) { mutableStateOf(false) }

    val ready = phase as? EditorPhase.Ready
    val readOnly = ready?.readOnly ?: true
    val dirty = ready != null && (textEdited || encoding != originalEncoding || bom != originalBom)

    LaunchedEffect(entry.node.key) {
        val result = runCatching {
            withContext(Dispatchers.IO) { loadText(entry, limit = MAX_EDIT_BYTES) }
        }
        result.onSuccess { loaded ->
            encoding = loaded.encoding
            bom = loaded.bom
            originalEncoding = loaded.encoding
            originalBom = loaded.bom
            phase = EditorPhase.Ready(loaded.text, loaded.readOnly)
        }.onFailure { err ->
            if (err is CancellationException) throw err
            phase = EditorPhase.Failed(err.message ?: err.javaClass.simpleName)
        }
    }

    // 查找结果：输入停顿片刻后再算，避免在每个按键上都扫整篇文本；结果有上限。
    LaunchedEffect(showFind, findQuery, caseSensitive, regex, textVersion, ready != null) {
        if (!showFind || findQuery.isEmpty() || phase !is EditorPhase.Ready) {
            matches = emptyList()
            findError = null
            return@LaunchedEffect
        }
        delay(120)
        val snapshot = controller.currentText()
        val result = withContext(Dispatchers.Default) {
            TextSearch.find(snapshot, findQuery, caseSensitive, regex)
        }
        matches = result.matches
        findError = result.error
        if (result.matches.isEmpty()) {
            matchIndex = 0
            pendingJump = false
        } else {
            val safe = matchIndex.coerceIn(0, result.matches.size - 1)
            matchIndex = safe
            if (pendingJump) {
                pendingJump = false
                controller.selectRange(result.matches[safe].start, result.matches[safe].end)
            }
        }
    }

    fun selectMatch(next: Int) {
        if (matches.isEmpty()) return
        val size = matches.size
        val index = ((next % size) + size) % size
        matchIndex = index
        controller.selectRange(matches[index].start, matches[index].end)
    }

    fun startSave(onSaved: (() -> Unit)? = null) {
        if (saving) return
        if (readOnly || !dirty) {
            onSaved?.invoke()
            return
        }
        val text = controller.currentText()
        val encodeAs = encoding
        val withBom = bom
        saving = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    TextFileStore.writeBytes(entry.node, TextCodec.encode(text, encodeAs, withBom))
                }
            }
            result.onSuccess {
                saving = false
                textEdited = false
                originalEncoding = encodeAs
                originalBom = withBom
                onSaved?.invoke()
                snackbarHostState.showSnackbar("已保存")
            }.onFailure { err ->
                if (err is CancellationException) throw err
                saving = false
                snackbarHostState.showSnackbar(
                    message = "保存失败：${err.message ?: err.javaClass.simpleName}",
                    withDismissAction = true,
                )
            }
        }
    }

    val requestClose: () -> Unit = {
        if (dirty) showLeaveDialog = true else onClose()
    }
    BackHandler {
        if (showFind) showFind = false else requestClose()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = c.ground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.ground,
                    titleContentColor = c.ink,
                    navigationIconContentColor = c.ink,
                    actionIconContentColor = c.ink,
                ),
                navigationIcon = {
                    IconButton(onClick = requestClose) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_arrow_left),
                            contentDescription = "返回",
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
                            text = editorSubtitle(phase, encoding, bom, readOnly, dirty, cursorLine, cursorColumn),
                            style = MaterialTheme.typography.labelSmall,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (ready != null) {
                        Box {
                            TextButton(
                                onClick = { if (!readOnly) showEncodingMenu = true },
                                enabled = !readOnly,
                            ) {
                                Text(
                                    text = shortEncodingLabel(encoding),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (readOnly) c.disabled else c.ink,
                                    maxLines = 1,
                                )
                            }
                            DropdownMenu(
                                expanded = showEncodingMenu,
                                onDismissRequest = { showEncodingMenu = false },
                            ) {
                                TextEncoding.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.label,
                                                color = if (option == encoding) c.signal else c.ink,
                                            )
                                        },
                                        trailingIcon = if (option == encoding) {
                                            {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_arke_check),
                                                    contentDescription = "当前编码",
                                                    tint = c.signal,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            showEncodingMenu = false
                                            if (option != encoding || bom != option.defaultBom) {
                                                encoding = option
                                                bom = option.defaultBom
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        if (!readOnly) {
                            IconButton(
                                onClick = { startSave() },
                                enabled = dirty && !saving,
                            ) {
                                if (saving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = c.signal,
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_arke_check),
                                        contentDescription = "保存",
                                        tint = if (dirty) c.signal else c.disabled,
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            if (ready != null) {
                EditorToolbar(
                    canUndo = canUndo && !readOnly,
                    canRedo = canRedo && !readOnly,
                    findOpen = showFind,
                    wrapLines = wrapLines,
                    onUndo = { controller.undo() },
                    onRedo = { controller.redo() },
                    onToggleFind = {
                        showFind = !showFind
                        if (showFind) pendingJump = true
                    },
                    onToggleWrap = {
                        wrapLines = !wrapLines
                        settings.editorWrapLines = wrapLines
                    },
                )
            }
            if (ready != null && showFind) {
                FindReplacePanel(
                    query = findQuery,
                    onQueryChange = {
                        findQuery = it
                        matchIndex = 0
                        pendingJump = true
                    },
                    replacement = replaceQuery,
                    onReplacementChange = { replaceQuery = it },
                    caseSensitive = caseSensitive,
                    onCaseSensitiveChange = {
                        caseSensitive = it
                        matchIndex = 0
                        pendingJump = true
                    },
                    regex = regex,
                    onRegexChange = {
                        regex = it
                        matchIndex = 0
                        pendingJump = true
                    },
                    error = findError,
                    matchCount = matches.size,
                    matchIndex = matchIndex,
                    readOnly = readOnly,
                    onPrev = { selectMatch(matchIndex - 1) },
                    onNext = { selectMatch(matchIndex + 1) },
                    onReplace = {
                        val target = matches.getOrNull(matchIndex) ?: return@FindReplacePanel
                        val snapshot = controller.currentText()
                        val replacement = if (regex) {
                            val expanded = TextSearch.expandReplacement(
                                snapshot, target, findQuery, replaceQuery, caseSensitive,
                            )
                            if (expanded.error != null) {
                                scope.launch { snackbarHostState.showSnackbar(expanded.error) }
                                return@FindReplacePanel
                            }
                            expanded.text.orEmpty()
                        } else {
                            replaceQuery
                        }
                        if (controller.replaceRange(target.start, target.end, replacement)) {
                            pendingJump = true
                            textVersion++
                        }
                    },
                    onReplaceAll = {
                        scope.launch {
                            val snapshot = controller.currentText()
                            val result = withContext(Dispatchers.Default) {
                                TextSearch.replace(snapshot, findQuery, replaceQuery, caseSensitive, regex)
                            }
                            if (result.error != null) {
                                snackbarHostState.showSnackbar(result.error)
                            } else if (result.count > 0) {
                                if (controller.currentText() != snapshot) {
                                    snackbarHostState.showSnackbar("文本已变化，请重新查找后替换")
                                } else if (controller.replaceWholeText(result.text)) {
                                    pendingJump = true
                                    textVersion++
                                    snackbarHostState.showSnackbar("已替换 ${result.count} 处")
                                }
                            }
                        }
                    },
                    onClose = { showFind = false },
                )
            }
            Box(Modifier.weight(1f)) {
                when (val current = phase) {
                    EditorPhase.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = c.signal)
                    }

                    is EditorPhase.Failed -> EditorFailed(current.message, onClose = onClose)

                    is EditorPhase.Ready -> key(entry.node.key) {
                        CodeEditor(
                            fileName = entry.name,
                            text = current.text,
                            readOnly = current.readOnly,
                            wrapLines = wrapLines,
                            palette = palette,
                            controller = controller,
                            onEdited = {
                                textEdited = true
                                textVersion++
                            },
                            onCursor = { line, column ->
                                cursorLine = line
                                cursorColumn = column
                            },
                            onHistoryChanged = { undoable, redoable ->
                                canUndo = undoable
                                canRedo = redoable
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    if (showLeaveDialog) {
        ArkeDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = "放弃未保存的修改？",
            subtitle = entry.name,
            buttons = {
                ArkeTextButton(text = "取消", onClick = { showLeaveDialog = false })
                ArkeTextButton(
                    text = "放弃",
                    danger = true,
                    onClick = {
                        showLeaveDialog = false
                        onClose()
                    },
                )
                ArkePrimaryButton(
                    text = "保存并退出",
                    enabled = !saving,
                    onClick = {
                        startSave {
                            showLeaveDialog = false
                            onClose()
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun EditorToolbar(
    canUndo: Boolean,
    canRedo: Boolean,
    findOpen: Boolean,
    wrapLines: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleFind: () -> Unit,
    onToggleWrap: () -> Unit,
) {
    val c = Arke.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        EditorToolbarButton(
            icon = R.drawable.ic_arke_undo,
            label = "撤销",
            enabled = canUndo,
            active = false,
            onClick = onUndo,
        )
        EditorToolbarButton(
            icon = R.drawable.ic_arke_redo,
            label = "重做",
            enabled = canRedo,
            active = false,
            onClick = onRedo,
        )
        EditorToolbarButton(
            icon = R.drawable.ic_arke_search,
            label = "查找与替换",
            enabled = true,
            active = findOpen,
            onClick = onToggleFind,
        )
        TextButton(
            onClick = onToggleWrap,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(36.dp),
        ) {
            Text(
                text = "换行",
                style = MaterialTheme.typography.labelMedium,
                color = if (wrapLines) c.signal else c.ink,
            )
        }
    }
}

@Composable
private fun EditorToolbarButton(
    icon: Int,
    label: String,
    enabled: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    val c = Arke.colors
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = when {
                !enabled -> c.disabled
                active -> c.signal
                else -> c.ink
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun EditorFailed(message: String, onClose: () -> Unit) {
    val c = Arke.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        ArkeSecondaryButton(text = "返回", onClick = onClose)
    }
}

private fun loadText(entry: Entry, limit: Int): LoadedText {
    val declared = entry.sizeBytes
    if (declared != null && declared > limit) {
        throw IllegalStateException("文件超过 ${limit / (1024 * 1024)} MB，暂不支持编辑，可以先在预览页查看")
    }
    val bytes = TextFileStore.readBytes(entry.node, limit) ?: throw IllegalStateException("无法打开这个文件")
    if (bytes.size > limit) {
        throw IllegalStateException("文件超过 ${limit / (1024 * 1024)} MB，暂不支持编辑，可以先在预览页查看")
    }
    return when (val decoded = TextCodec.detect(bytes)) {
        is TextDecode.Binary -> throw IllegalStateException("这个文件看起来是二进制内容，无法当作文本编辑")
        is TextDecode.Ok -> LoadedText(
            text = decoded.text,
            encoding = decoded.encoding,
            bom = decoded.bom,
            readOnly = !TextFileStore.isWritable(entry.node),
        )
    }
}

private fun shortEncodingLabel(encoding: TextEncoding): String = when (encoding) {
    TextEncoding.UTF_8 -> "UTF-8"
    TextEncoding.UTF_8_BOM -> "UTF-8 BOM"
    TextEncoding.GB18030 -> "GB18030"
    TextEncoding.UTF_16_LE -> "UTF-16 LE"
    TextEncoding.UTF_16_BE -> "UTF-16 BE"
}

private fun editorSubtitle(
    phase: EditorPhase,
    encoding: TextEncoding,
    bom: Boolean,
    readOnly: Boolean,
    dirty: Boolean,
    line: Int,
    column: Int,
): String {
    if (phase !is EditorPhase.Ready) return "读取中…"
    val parts = buildList {
        add(
            when {
                encoding == TextEncoding.UTF_16_LE && !bom -> "UTF-16 LE（无 BOM）"
                encoding == TextEncoding.UTF_16_BE && !bom -> "UTF-16 BE（无 BOM）"
                else -> encoding.label
            },
        )
        if (readOnly) add("只读")
        if (dirty) add("已修改")
        add("行 $line，列 $column")
    }
    return parts.joinToString(" · ")
}
