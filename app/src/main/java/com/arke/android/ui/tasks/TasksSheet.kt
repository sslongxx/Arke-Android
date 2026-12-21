package com.arke.android.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.task.FileTask
import com.arke.android.core.task.TaskKind
import com.arke.android.core.task.TaskStatus
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeColors
import com.arke.android.ui.theme.ArkeTextButton

/** 主界面顶部的活动任务条：有任务在跑/排队/等确认时出现，点击打开任务面板。 */
@Composable
internal fun TaskStrip(task: FileTask, queued: Int, onClick: () -> Unit) {
    val c = Arke.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.signalWash)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (task.status == TaskStatus.WAITING_CONFLICT) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_info),
                contentDescription = null,
                tint = c.signal,
                modifier = Modifier.size(16.dp),
            )
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = c.signal,
                trackColor = c.wash,
                strokeWidth = 2.dp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodySmall,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = taskStripDetail(task, queued),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "查看",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = c.signal,
        )
    }
}

private fun taskStripDetail(task: FileTask, queued: Int): String {
    val extra = if (queued > 0 && task.status != TaskStatus.QUEUED) " · 另有 $queued 项排队" else ""
    return when (task.status) {
        TaskStatus.WAITING_CONFLICT ->
            "等待确认「${task.conflict?.entryName.orEmpty()}」如何处理"

        TaskStatus.RUNNING -> (task.detail ?: "进行中…") + extra
        TaskStatus.QUEUED -> if (queued > 1) "排队中 · 前面还有 ${queued - 1} 项" else "排队中"
        else -> task.resultMessage ?: ""
    }
}

/** 任务面板：进行中（可取消 / 处理冲突）与最近结束的任务。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TasksSheet(
    tasks: List<FileTask>,
    onCancel: (Long) -> Unit,
    onClearFinished: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Arke.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val active = tasks.filter { it.status.isActive }.sortedBy { it.id }
    val finished = tasks.filter { it.status.isFinished }
        .sortedByDescending { it.finishedAt ?: it.id }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.overlay,
        contentColor = c.ink,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.lineStrong) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "任务",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                )
                ArkeTextButton(
                    text = "清除已完成",
                    onClick = onClearFinished,
                    enabled = finished.isNotEmpty(),
                )
            }
            if (tasks.isEmpty()) {
                Text(
                    text = "没有任务。复制、移动、删除、压缩、解压会在这里显示进度；切到后台也会继续。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
                    if (active.isNotEmpty()) {
                        item(key = "label:active") { TaskSectionLabel("进行中") }
                        items(active, key = { it.id }) { task ->
                            TaskRow(
                                task = task,
                                onCancel = if (task.status == TaskStatus.QUEUED ||
                                    task.status == TaskStatus.RUNNING ||
                                    task.status == TaskStatus.WAITING_CONFLICT
                                ) {
                                    { onCancel(task.id) }
                                } else {
                                    null
                                },
                                onDismissSheet = onDismiss,
                            )
                        }
                    }
                    if (finished.isNotEmpty()) {
                        item(key = "label:finished") { TaskSectionLabel("最近") }
                        items(finished, key = { "f:${it.id}" }) { task ->
                            TaskRow(task = task, onCancel = null, onDismissSheet = onDismiss)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = Arke.colors.muted,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 2.dp),
    )
}

@Composable
private fun TaskRow(task: FileTask, onCancel: (() -> Unit)?, onDismissSheet: () -> Unit) {
    val c = Arke.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(iconFor(task.kind)),
                contentDescription = null,
                tint = tintFor(task.status, c),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = rowDetail(task),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = if (task.status == TaskStatus.FAILED || task.status == TaskStatus.INTERRUPTED) {
                        c.danger
                    } else {
                        c.muted
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                task.status == TaskStatus.WAITING_CONFLICT -> ArkeTextButton(
                    text = "处理",
                    onClick = onDismissSheet,
                )

                onCancel != null -> ArkeTextButton(
                    text = "取消",
                    onClick = onCancel,
                    danger = true,
                )
            }
        }
        if (task.status == TaskStatus.RUNNING) {
            val progress = task.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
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
        }
    }
}

private fun rowDetail(task: FileTask): String = when (task.status) {
    TaskStatus.WAITING_CONFLICT ->
        "等待确认：「${task.conflict?.entryName.orEmpty()}」已存在，点「处理」选择保留两者、覆盖或跳过"

    TaskStatus.RUNNING -> task.detail ?: "进行中…"
    TaskStatus.QUEUED -> "排队中"
    TaskStatus.DONE -> task.resultMessage ?: "已完成"
    TaskStatus.FAILED -> task.resultMessage ?: "失败"
    TaskStatus.CANCELLED -> task.resultMessage ?: "已取消"
    TaskStatus.INTERRUPTED -> task.resultMessage ?: "应用在任务完成前被关闭"
}

private fun iconFor(kind: TaskKind): Int = when (kind) {
    TaskKind.COPY -> R.drawable.ic_arke_copy
    TaskKind.MOVE -> R.drawable.ic_arke_cut
    TaskKind.TRASH -> R.drawable.ic_arke_trash
    TaskKind.COMPRESS, TaskKind.EXTRACT -> R.drawable.ic_arke_zip
    TaskKind.RECEIVE -> R.drawable.ic_arke_folder_plus
}

private fun tintFor(status: TaskStatus, c: ArkeColors): androidx.compose.ui.graphics.Color = when (status) {
    TaskStatus.FAILED, TaskStatus.INTERRUPTED -> c.danger
    TaskStatus.CANCELLED -> c.subtle
    TaskStatus.DONE -> c.muted
    else -> c.signal
}
