package com.arke.android.ui.browser

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.arke.android.core.ConflictDecision
import com.arke.android.core.Entry
import com.arke.android.core.RenamePlan
import com.arke.android.core.RenameRule
import com.arke.android.core.extensionOf
import com.arke.android.core.planBatchRename
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 打开批量重命名时拍下的快照：选中的项，以及同级未选中的名字（用来判断冲突）。 */
internal data class BatchTargets(val entries: List<Entry>, val reservedNames: Set<String>)

/** 粘贴遇到同名项时的询问框：保留两者 / 覆盖 / 跳过 / 取消剩余；可勾选后续沿用。 */
@Composable
internal fun ConflictDialog(prompt: ConflictPrompt, onAnswer: (ConflictDecision?, Boolean) -> Unit) {
    var applyAll by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { onAnswer(null, false) }) {
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("目标位置已有同名项目", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "「${prompt.entryName}」已存在（第 ${prompt.index}/${prompt.total} 项）。要如何处理？",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (prompt.existingIsDirectory) {
                    Text(
                        text = "已有的同名项目是文件夹，选「覆盖」会连同里面的内容一起删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { applyAll = !applyAll },
                ) {
                    Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                    Text("后续冲突都这样处理", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = { onAnswer(ConflictDecision.KEEP_BOTH, applyAll) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("保留两者（自动加序号）") }
                Button(
                    onClick = { onAnswer(ConflictDecision.OVERWRITE, applyAll) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) { Text("覆盖已有项目") }
                Button(
                    onClick = { onAnswer(ConflictDecision.SKIP, applyAll) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) { Text("跳过这一项") }
                TextButton(onClick = { onAnswer(null, false) }, modifier = Modifier.fillMaxWidth()) {
                    Text("取消剩余操作", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** 批量重命名：加序号（前缀 + 起始序号 + 位数 + 保留扩展名）或查找替换，带实时预览。 */
@Composable
internal fun BatchRenameDialog(
    entries: List<Entry>,
    reservedNames: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (RenamePlan) -> Unit,
) {
    var numberedMode by remember { mutableStateOf(true) }
    var prefix by remember { mutableStateOf("") }
    var startText by remember { mutableStateOf("1") }
    var digitsText by remember { mutableStateOf("3") }
    var keepExtension by remember { mutableStateOf(true) }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    val rule: RenameRule = if (numberedMode) {
        RenameRule.Numbered(
            prefix = prefix,
            start = startText.toIntOrNull() ?: 1,
            digits = (digitsText.toIntOrNull() ?: 3).coerceIn(1, 6),
            keepExtension = keepExtension,
        )
    } else {
        RenameRule.Replace(findText, replaceText)
    }
    val plan = remember(entries, rule, reservedNames) { planBatchRename(entries, rule, reservedNames) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量重命名（${entries.size} 项）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = numberedMode, onClick = { numberedMode = true }, label = { Text("加序号") })
                    FilterChip(selected = !numberedMode, onClick = { numberedMode = false }, label = { Text("查找替换") })
                }
                if (numberedMode) {
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        singleLine = true,
                        label = { Text("前缀") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it.filter { ch -> ch.isDigit() }.take(6) },
                            singleLine = true,
                            label = { Text("起始序号") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = digitsText,
                            onValueChange = { digitsText = it.filter { ch -> ch.isDigit() }.take(1) },
                            singleLine = true,
                            label = { Text("位数") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { keepExtension = !keepExtension },
                    ) {
                        Checkbox(checked = keepExtension, onCheckedChange = { keepExtension = it })
                        Text("保留原扩展名", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it },
                        singleLine = true,
                        label = { Text("查找") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = replaceText,
                        onValueChange = { replaceText = it },
                        singleLine = true,
                        label = { Text("替换为（可留空）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = "预览",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                plan.previews.take(4).forEach { preview ->
                    Text(
                        text = if (preview.changed) {
                            "${preview.entry.name} → ${preview.newName}"
                        } else {
                            "${preview.entry.name}（不变）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (plan.previews.size > 4) {
                    Text(
                        text = "… 还有 ${plan.previews.size - 4} 项",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (plan.error != null) {
                    Text(plan.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (!numberedMode && findText.isEmpty()) {
                    Text(
                        text = "输入要查找的文字",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(plan) },
                enabled = plan.error == null && plan.changedCount > 0,
            ) { Text("重命名 ${plan.changedCount} 项") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private sealed interface PropertiesState {
    data object Computing : PropertiesState
    data class Sha(val value: String) : PropertiesState
    data class Folder(val count: Int, val bytes: Long) : PropertiesState
    data class Failed(val message: String) : PropertiesState
}

/** 属性页：名称/位置/类型/大小/修改时间；文件算 SHA-256，文件夹统计条目数与总大小。 */
@Composable
internal fun PropertiesDialog(entry: Entry, viewModel: BrowserViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var state by remember(entry.node.key) { mutableStateOf<PropertiesState>(PropertiesState.Computing) }
    var progressBytes by remember(entry.node.key) { mutableStateOf(0L) }
    var progressCount by remember(entry.node.key) { mutableStateOf(0L) }
    LaunchedEffect(entry.node.key) {
        state = PropertiesState.Computing
        if (entry.isDirectory) {
            try {
                val (count, bytes) = viewModel.computeDirectorySummary(entry) { seen -> progressCount = seen }
                state = PropertiesState.Folder(count, bytes)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                state = PropertiesState.Failed(t.message ?: "无法统计")
            }
        } else {
            try {
                val sha = viewModel.computeSha256(entry) { done -> progressBytes = done }
                state = PropertiesState.Sha(sha)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                state = PropertiesState.Failed(t.message ?: "无法计算")
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("属性") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PropertyText("名称", entry.name)
                PropertyText("位置", viewModel.describeLocation(entry))
                PropertyText("类型", propertyTypeLabel(entry))
                if (entry.isDirectory) {
                    entry.modifiedAt?.let { PropertyText("修改时间", formatFullTime(it)) }
                    when (val s = state) {
                        is PropertiesState.Computing -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "正在统计内容… 已扫描 $progressCount 项",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        is PropertiesState.Folder -> {
                            PropertyText("包含", "${s.count} 项")
                            PropertyText("合计大小", Formatter.formatShortFileSize(context, s.bytes))
                        }

                        is PropertiesState.Failed -> Text(
                            text = "统计失败：${s.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )

                        is PropertiesState.Sha -> Unit
                    }
                } else {
                    entry.sizeBytes?.let { PropertyText("大小", Formatter.formatShortFileSize(context, it)) }
                    entry.modifiedAt?.let { PropertyText("修改时间", formatFullTime(it)) }
                    when (val s = state) {
                        is PropertiesState.Computing -> {
                            PropertyTextLabel("SHA-256")
                            val total = entry.sizeBytes ?: 0L
                            if (total > 0) {
                                LinearProgressIndicator(
                                    progress = { (progressBytes.toFloat() / total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "正在计算 ${(progressBytes * 100 / total).coerceIn(0, 100)}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = "正在计算…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        is PropertiesState.Sha -> {
                            PropertyTextLabel("SHA-256")
                            SelectionContainer {
                                Text(s.value, style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        is PropertiesState.Failed -> Text(
                            text = "SHA-256 计算失败：${s.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )

                        is PropertiesState.Folder -> Unit
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun PropertyTextLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PropertyText(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PropertyTextLabel(label)
        SelectionContainer {
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun propertyTypeLabel(entry: Entry): String {
    if (entry.isDirectory) return "文件夹"
    val ext = extensionOf(entry.name)
    return if (ext.isEmpty()) "文件" else "${ext.uppercase()} 文件"
}

private fun formatFullTime(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
