package com.arke.android.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.files.FileKind
import com.arke.android.core.files.fileKindOf
import com.arke.android.core.prefs.ViewMode
import com.arke.android.core.storage.Entry
import com.arke.android.core.storage.EntryAction
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeCard
import com.arke.android.ui.theme.ArkePrimaryButton
import kotlinx.coroutines.launch

/** 一个浏览栏的主体：列目录 / 搜索 / 双栏标题条都在这里，各栏状态互相独立。 */
@Composable
internal fun PaneHost(
    viewModel: BrowserViewModel,
    ui: BrowserUiState,
    paneId: Int,
    active: Boolean,
    dualPane: Boolean,
    onPreview: (Entry) -> Unit,
    onRequestJump: (Int) -> Unit,
    onRequestPermission: () -> Unit,
    onOpenWith: (Entry) -> Unit,
    onRequestRemote: () -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val ps by viewModel.paneFlow(paneId).collectAsState()
    val scope = rememberCoroutineScope()
    val c = Arke.colors

    fun showUnsupported(entry: Entry) {
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "暂不支持预览 .${entry.name.substringAfterLast('.', "未知")}",
                actionLabel = "用其他应用打开",
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) onOpenWith(entry)
        }
    }

    fun handleClick(entry: Entry) {
        if (!active) viewModel.selectPane(paneId)
        when {
            // 「存储位置」页里的「添加网络位置」入口：打开连接管理，不是真实目录
            entry.action == EntryAction.ADD_REMOTE -> onRequestRemote()

            ps.selectedKeys.isNotEmpty() -> viewModel.toggleSelection(paneId, entry)

            entry.isDirectory -> {
                if (entry.requiresAllFilesAccess && !ui.permissionGranted) {
                    scope.launch {
                        snackbarHostState.showSnackbar("需要先授予「所有文件访问」权限")
                    }
                    onRequestPermission()
                } else {
                    viewModel.enter(paneId, entry)
                }
            }

            fileKindOf(entry.name) != FileKind.UNKNOWN -> onPreview(entry)

            else -> showUnsupported(entry)
        }
    }

    fun handleSearchHit(item: SearchResultItem) {
        if (!active) viewModel.selectPane(paneId)
        val entry = item.entry
        if (entry.isDirectory) {
            viewModel.openSearchFolder(paneId, entry)
            return
        }
        if (fileKindOf(entry.name) != FileKind.UNKNOWN) {
            viewModel.submitSearch(paneId)
            onPreview(entry)
            return
        }
        showUnsupported(entry)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (dualPane && active) c.activePaper else c.paper,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (dualPane) {
                PaneHeader(
                    state = ps,
                    active = active,
                    onActivate = { viewModel.selectPane(paneId) },
                    onJump = {
                        viewModel.selectPane(paneId)
                        onRequestJump(paneId)
                    },
                )
            }
            if (ps.searchOpen && dualPane) {
                PaneSearchBar(
                    query = ps.query,
                    placeholder = if (ps.searchGlobal) "全盘搜索（即输即搜）" else "搜索当前文件夹",
                    onQueryChange = { viewModel.setQuery(paneId, it) },
                    onSubmit = { viewModel.submitSearch(paneId) },
                    onClose = { viewModel.closeSearch(paneId) },
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    ps.loading -> CircularProgressIndicator(
                        color = c.signal,
                        modifier = Modifier.align(Alignment.Center),
                    )

                    ps.error != null -> ErrorState(
                        message = ps.error.orEmpty(),
                        onRetry = { viewModel.refresh(paneId) },
                        modifier = Modifier.align(Alignment.Center),
                    )

                    ps.searchOpen -> SearchPane(
                        state = ps,
                        ui = ui,
                        viewModel = viewModel,
                        paneId = paneId,
                        onEntryClick = ::handleClick,
                        onSearchHitClick = ::handleSearchHit,
                        modifier = Modifier.fillMaxSize(),
                    )

                    ps.entries.isEmpty() -> EmptyState(Modifier.align(Alignment.Center))

                    else -> Column(modifier = Modifier.fillMaxSize()) {
                        if (ps.isVolumesPlace && !ui.permissionGranted) {
                            PermissionCard(onGrant = onRequestPermission)
                        }
                        if (ps.isVolumesPlace) {
                            GlobalSearchCard(state = ui, onClick = { viewModel.openSearch(paneId) })
                        }
                        val effectiveView = if (ps.isVolumesPlace) ViewMode.LIST else ps.viewMode
                        val onEntryLongClick: (Entry) -> Unit = { entry ->
                            if (!entry.requiresAllFilesAccess && !ps.isVolumesPlace) {
                                if (!active) viewModel.selectPane(paneId)
                                viewModel.toggleSelection(paneId, entry)
                            }
                        }
                        when (effectiveView) {
                            ViewMode.LIST -> EntryList(
                                entries = ps.entries,
                                selectedKeys = ps.selectedKeys,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = ::handleClick,
                                onLongClick = onEntryLongClick,
                            )

                            ViewMode.GRID -> EntryGrid(
                                entries = ps.entries,
                                selectedKeys = ps.selectedKeys,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = ::handleClick,
                                onLongClick = onEntryLongClick,
                            )

                            ViewMode.PHOTO -> PhotoGrid(
                                entries = ps.entries,
                                selectedKeys = ps.selectedKeys,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = ::handleClick,
                                onLongClick = onEntryLongClick,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(onGrant: () -> Unit, modifier: Modifier = Modifier) {
    val c = Arke.colors
    ArkeCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_drive),
                    contentDescription = null,
                    tint = c.signal,
                    modifier = Modifier.size(20.dp),
                )
                Text("需要「所有文件访问」权限", style = MaterialTheme.typography.titleSmall, color = c.ink)
            }
            Text(
                text = "授权后才能浏览、修改内部存储和 SD 卡里的文件；应用专属目录不需要这个权限。\n" +
                    "点「去授权」打开系统设置页，打开开关后返回本页自动生效。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            ArkePrimaryButton(text = "去授权", onClick = onGrant)
        }
    }
}

@Composable
private fun GlobalSearchCard(state: BrowserUiState, onClick: () -> Unit) {
    val c = Arke.colors
    val roots = state.indexRootsLabel.ifEmpty { "本机存储" }
    ArkeCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_search),
                contentDescription = null,
                tint = c.signal,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("全盘搜索", style = MaterialTheme.typography.titleSmall, color = c.ink)
                Text(
                    text = "在${roots}里即输即搜 · ${indexStatusLine(state)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_arke_chevron_right),
                contentDescription = null,
                tint = c.subtle,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
