package com.arke.android.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.arke.android.core.Entry

private val TYPE_CHIPS = listOf(
    "图片" to "type:image",
    "文档" to "type:document",
    "视频" to "type:video",
    "音频" to "type:audio",
    "代码" to "type:code",
    "压缩包" to "type:archive",
    "文件夹" to "type:folder",
)

internal fun queryTokens(query: String): List<String> =
    query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

internal fun hasQueryToken(query: String, token: String): Boolean =
    queryTokens(query).any { it.equals(token, ignoreCase = true) }

internal fun hasContentTerm(query: String): Boolean =
    queryTokens(query).any { it.startsWith("content:", ignoreCase = true) }

/** 只取用于高亮的纯关键词：去掉条件词（ext:/size:/…）、否定词与逻辑符号。 */
internal fun highlightTokens(query: String): List<String> =
    queryTokens(query)
        .map { it.trim('"', '\'') }
        .filter { token ->
            token.isNotEmpty() &&
                !token.contains(':') &&
                !token.startsWith("-") &&
                !token.startsWith("!") &&
                token != "|" &&
                !token.equals("OR", ignoreCase = true)
        }

/** 把 [text] 里命中关键词的部分标成主题色加粗。 */
internal fun buildHighlighted(text: String, tokens: List<String>, color: Color): AnnotatedString {
    if (tokens.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase()
    val marks = BooleanArray(text.length)
    var any = false
    for (token in tokens) {
        val needle = token.lowercase()
        if (needle.isEmpty()) continue
        var from = 0
        while (from <= lower.length - needle.length) {
            val idx = lower.indexOf(needle, from)
            if (idx < 0) break
            for (i in idx until idx + needle.length) marks[i] = true
            any = true
            from = idx + needle.length.coerceAtLeast(1)
        }
    }
    if (!any) return AnnotatedString(text)
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val start = i
            val mark = marks[i]
            while (i < text.length && marks[i] == mark) i++
            if (mark) {
                withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) {
                    append(text.substring(start, i))
                }
            } else {
                append(text.substring(start, i))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchTopBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出搜索")
            }
        },
        title = {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyLarge) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        },
        actions = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = "清空搜索词")
                }
            }
        },
    )
}

/** 双栏模式下嵌在某个栏里的紧凑搜索栏。 */
@Composable
internal fun PaneSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出搜索")
        }
        TextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }) {
                Icon(Icons.Filled.Close, contentDescription = "清空搜索词")
            }
        }
    }
}

@Composable
private fun SearchChipRow(
    query: String,
    global: Boolean,
    recursive: Boolean,
    onGlobalChange: (Boolean) -> Unit,
    onRecursiveChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
) {
    val tokens = remember(query) { queryTokens(query) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = global,
            onClick = { onGlobalChange(!global) },
            label = { Text("全盘搜索") },
        )
        FilterChip(
            selected = recursive && !global,
            onClick = { onRecursiveChange(!recursive) },
            enabled = !global,
            label = { Text("包含子文件夹") },
        )
        TYPE_CHIPS.forEach { (label, token) ->
            val active = hasQueryToken(query, token)
            FilterChip(
                selected = active,
                onClick = {
                    val next = if (active) {
                        tokens.filterNot { it.equals(token, ignoreCase = true) }
                    } else {
                        tokens + token
                    }
                    onQueryChange(next.joinToString(" "))
                },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun SearchHistoryRow(
    history: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "最近搜索",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClear) { Text("清空") }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            history.forEach { item ->
                SuggestionChip(
                    onClick = { onPick(item) },
                    label = {
                        Text(
                            text = item,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
internal fun SearchPane(
    state: PaneUiState,
    ui: BrowserUiState,
    viewModel: BrowserViewModel,
    paneId: Int,
    onEntryClick: (Entry) -> Unit,
    onSearchHitClick: (SearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SearchChipRow(
            query = state.query,
            global = state.searchGlobal,
            recursive = state.recursive,
            onGlobalChange = { viewModel.setGlobal(paneId, it) },
            onRecursiveChange = { viewModel.setRecursive(paneId, it) },
            onQueryChange = { viewModel.setQuery(paneId, it) },
        )
        if (state.query.isBlank() && ui.searchHistory.isNotEmpty()) {
            SearchHistoryRow(
                history = ui.searchHistory,
                onPick = { viewModel.setQuery(paneId, it) },
                onClear = viewModel::clearSearchHistory,
            )
        }
        if (state.searchGlobal) {
            GlobalSearchResults(
                state = state,
                ui = ui,
                onRebuild = viewModel::rebuildIndex,
                onSearchHitClick = onSearchHitClick,
                modifier = Modifier.weight(1f),
            )
        } else if (state.recursive) {
            RecursiveResults(
                state = state,
                onSearchHitClick = onSearchHitClick,
                modifier = Modifier.weight(1f),
            )
        } else {
            CurrentFolderFilter(
                state = state,
                viewModel = viewModel,
                paneId = paneId,
                onEntryClick = onEntryClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun GlobalSearchResults(
    state: PaneUiState,
    ui: BrowserUiState,
    onRebuild: () -> Unit,
    onSearchHitClick: (SearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append(indexStatusLine(ui))
                        if (ui.indexRootsLabel.isNotEmpty()) append(" · 覆盖 ${ui.indexRootsLabel}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.query.isNotBlank() && !hasContentTerm(state.query)) {
                    Text(
                        text = if (state.searchRunning) {
                            "正在查找…"
                        } else {
                            "命中 ${state.searchMatched} 项"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onRebuild) { Text("重建索引") }
        }
        if (state.query.isNotBlank()) {
            if (hasContentTerm(state.query)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "全盘索引只匹配文件名和条件，不读文件内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "要按内容找，请关掉「全盘搜索」并打开「包含子文件夹」，在当前文件夹里搜。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            } else if (state.searchTruncated || state.searchMatched > state.searchHits.size) {
                Text(
                    text = "只列出前 ${state.searchHits.size} 项，关键词再具体一些可以缩小范围",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }
        }

        val contentTerm = state.query.isNotBlank() && hasContentTerm(state.query)
        when {
            state.query.isBlank() -> GlobalSearchHint(
                indexRootsLabel = ui.indexRootsLabel,
                modifier = Modifier.fillMaxSize(),
            )

            contentTerm -> Box(Modifier.fillMaxSize())

            state.searchHits.isNotEmpty() -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(
                    state.searchHits,
                    key = { index, item -> "${item.entry.node.key}#$index" },
                ) { _, item ->
                    SearchHitRow(item = item, query = state.query, onClick = { onSearchHitClick(item) })
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 74.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }

            state.searchRunning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )
            }

            else -> FilterEmptyState(
                hint = "换个文件名关键词试试；全盘索引只匹配名称和筛选条件，不搜文件内容。",
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun GlobalSearchHint(indexRootsLabel: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text("全盘即输即搜", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "在${indexRootsLabel.ifEmpty { "本机存储" }}里按文件名搜索，输入即出结果；支持拼音首字母、模糊匹配和条件筛选：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "ext:pdf   type:image   size:>10mb\ndm:today   file:   folder:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "索引保存在应用目录里，下次打开直接可用；文件有变化时可点右上角「重建索引」。content: 内容搜索请在「包含子文件夹」里用。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CurrentFolderFilter(
    state: PaneUiState,
    viewModel: BrowserViewModel,
    paneId: Int,
    onEntryClick: (Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Text(
                text = buildString {
                    append("筛选结果 ${state.visibleEntries.size} / ${state.entries.size} 项")
                    if (state.query.isBlank()) append(" · 输入名称或 ext:pdf 等条件")
                    if (state.similarCount > 0) append(" · 其中 ${state.similarCount} 项为近似匹配")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasContentTerm(state.query)) {
                Text(
                    text = "content: 内容搜索需要打开「包含子文件夹」",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        if (state.visibleEntries.isEmpty() && state.query.isNotBlank()) {
            FilterEmptyState(modifier = Modifier.weight(1f))
        } else {
            EntryList(
                entries = state.visibleEntries,
                selectedKeys = state.selectedKeys,
                modifier = Modifier.weight(1f),
                highlightQuery = state.query,
                onClick = onEntryClick,
                onLongClick = { entry ->
                    if (!entry.requiresAllFilesAccess) viewModel.toggleSelection(paneId, entry)
                },
            )
        }
    }
}

@Composable
private fun RecursiveResults(
    state: PaneUiState,
    onSearchHitClick: (SearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.query.isBlank()) {
        SearchHint(modifier = modifier)
        return
    }
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Text(
                text = buildString {
                    append(if (state.searchRunning) "正在搜索 · " else "搜索完成 · ")
                    append("已扫描 ${state.searchScanned} 项 · 命中 ${state.searchMatched} 项")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.searchFromSaf) {
                Text(
                    text = "SAF 目录：按名称和筛选条件搜索，不支持 content: 内容搜索",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.searchErrors > 0) {
                Text(
                    text = "有 ${state.searchErrors} 个目录读取失败，已跳过",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.searchTruncated || state.searchMatched > state.searchHits.size) {
                Text(
                    text = "只列出前 ${state.searchHits.size} 项，关键词再具体一些可以缩小范围",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            state.searchHits.isNotEmpty() -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(
                    state.searchHits,
                    key = { index, item -> "${item.entry.node.key}#$index" },
                ) { _, item ->
                    SearchHitRow(item = item, query = state.query, onClick = { onSearchHitClick(item) })
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 74.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }

            state.searchRunning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )
            }

            else -> FilterEmptyState(modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SearchHint(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text("搜索当前文件夹及子文件夹", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "直接输入名称即可，支持拼音首字母和多个词；也可以加条件：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "ext:pdf   type:image   size:>10mb\ndm:today   file:   folder:   content:关键词",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "content: 会读取本地文件内容，SAF 目录不支持；关掉「包含子文件夹」则只在当前目录筛选。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchHitRow(item: SearchResultItem, query: String, onClick: () -> Unit) {
    val entry = item.entry
    val location = if (item.relativePath.isNotEmpty() && item.relativePath != entry.name) {
        item.relativePath
    } else {
        entrySubtitle(entry).orEmpty()
    }
    val tokens = remember(query) { highlightTokens(query) }
    val highlightColor = MaterialTheme.colorScheme.primary
    val nameText = remember(entry.name, tokens, highlightColor) {
        buildHighlighted(entry.name, tokens, highlightColor)
    }
    val snippetText = remember(item.snippet, tokens, highlightColor) {
        val raw = item.snippet?.trim().orEmpty()
        if (raw.isEmpty()) null else buildHighlighted(raw, tokens, highlightColor)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(40.dp),
        ) {
            if (canThumbnail(entry, folders = false)) {
                EntryThumb(entry, modifier = Modifier.fillMaxSize())
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = entryIcon(entry),
                        contentDescription = null,
                        tint = if (entry.isDirectory) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = nameText,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (location.isNotEmpty()) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            if (snippetText != null) {
                Text(
                    text = snippetText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun FilterEmptyState(
    modifier: Modifier = Modifier,
    hint: String = "换个关键词，或者打开「包含子文件夹」搜索更深一层。",
) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text("没有匹配的项", style = MaterialTheme.typography.titleMedium)
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
