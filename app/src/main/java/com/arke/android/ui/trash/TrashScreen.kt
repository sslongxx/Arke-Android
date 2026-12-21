package com.arke.android.ui.trash

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.storage.TrashItem
import com.arke.android.ui.icons.ArkeNameIcon
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkePaper
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.util.Date
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    viewModel: TrashViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<TrashItem?>(null) }

    BackHandler(onBack = onClose)

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    val c = Arke.colors
    Scaffold(
        containerColor = c.ground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.ground,
                    navigationIconContentColor = c.ink,
                    actionIconContentColor = c.ink,
                    titleContentColor = c.ink,
                ),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_arrow_left),
                            contentDescription = "返回",
                            tint = c.ink,
                        )
                    }
                },
                title = {
                    Column {
                        Text("回收站", style = MaterialTheme.typography.titleMedium, color = c.ink)
                        Text(
                            text = "Android/data/${context.packageName}/files/ArkeTrash",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                },
                actions = {
                    if (state.items.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arke_trash),
                                contentDescription = "清空回收站",
                                tint = c.ink,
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
            ArkePaper(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        state.loading -> CircularProgressIndicator(
                            color = c.signal,
                            modifier = Modifier.align(Alignment.Center),
                        )

                        state.items.isEmpty() -> Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arke_trash),
                                contentDescription = null,
                                tint = c.subtle,
                                modifier = Modifier.size(44.dp),
                            )
                            Text("回收站是空的", style = MaterialTheme.typography.titleSmall, color = c.ink)
                            Text(
                                text = "在文件列表里长按多选，删除的项目会先放到这里，可以还原。",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.muted,
                                textAlign = TextAlign.Center,
                            )
                        }

                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                        ) {
                            items(state.items, key = { it.key }) { item ->
                                TrashRow(
                                    item = item,
                                    onRestore = { viewModel.restore(item) },
                                    onDelete = { pendingDelete = item },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ArkeDialog(
            onDismissRequest = { confirmClear = false },
            title = "清空回收站？",
            subtitle = "将永久删除回收站里的 ${state.items.size} 项，无法恢复。",
            buttons = {
                ArkeTextButton(text = "取消", onClick = { confirmClear = false })
                ArkePrimaryButton(
                    text = "清空",
                    danger = true,
                    onClick = {
                        confirmClear = false
                        viewModel.clearAll()
                    },
                )
            },
        )
    }

    pendingDelete?.let { item ->
        ArkeDialog(
            onDismissRequest = { pendingDelete = null },
            title = "永久删除？",
            subtitle = "「${item.name}」将被永久删除，无法恢复。",
            buttons = {
                ArkeTextButton(text = "取消", onClick = { pendingDelete = null })
                ArkePrimaryButton(
                    text = "永久删除",
                    danger = true,
                    onClick = {
                        pendingDelete = null
                        viewModel.deleteForever(item)
                    },
                )
            },
        )
    }

    state.busy?.let { title ->
        ArkeDialog(
            onDismissRequest = {},
            title = "请稍候",
            buttons = {},
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = c.signal,
                )
                Spacer(Modifier.width(14.dp))
                Text(title, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            }
        }
    }
}

@Composable
private fun TrashRow(item: TrashItem, onRestore: () -> Unit, onDelete: () -> Unit) {
    val c = Arke.colors
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            ArkeNameIcon(
                name = item.name,
                isDirectory = item.isDirectory,
                size = 30.dp,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle(item, context),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = c.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRestore) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_restore),
                contentDescription = "还原",
                tint = c.signal,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_trash),
                contentDescription = "永久删除",
                tint = c.danger,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun subtitle(item: TrashItem, context: android.content.Context): String {
    val parts = buildList {
        item.sizeBytes?.let { add(Formatter.formatShortFileSize(context, it)) }
        add("删除于 " + DateFormat.getMediumDateFormat(context).format(Date(item.deletedAt)))
        add("原位置：" + item.originalLocation)
    }
    return parts.joinToString(" · ")
}
