package com.arke.android.ui.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.arke.android.R
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 压缩包内重命名 / 新建文件夹共用的一行输入对话框。 */
@Composable
internal fun ArchiveTextDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = confirmLabel,
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text.trim()) },
            )
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            label = { Text(label) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun ArchiveConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    danger: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(text = confirmLabel, danger = danger, onClick = onConfirm)
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Arke.colors.muted,
        )
    }
}

/** 压缩包密码输入：预填上次用过的密码，输错时由调用方带上新提示重新打开。 */
@Composable
internal fun ArchivePasswordDialog(
    message: String?,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "输入压缩包密码",
        subtitle = message,
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = "确定",
                enabled = text.isNotEmpty(),
                onClick = { onConfirm(text) },
            )
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            label = { Text("密码") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 选择解压目标文件夹（仅本机路径；在应用内浏览，不依赖 SAF）。 */
@Composable
internal fun ArchiveFolderPickerDialog(
    initialDir: File,
    archiveDir: File?,
    onDismiss: () -> Unit,
    onPick: (File) -> Unit,
) {
    val c = Arke.colors
    var current by remember { mutableStateOf(initialDir) }
    var children by remember { mutableStateOf<List<File>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val downloads = remember { File("/storage/emulated/0/Download") }
    val internalRoot = remember { File("/storage/emulated/0") }

    LaunchedEffect(current) {
        loading = true
        children = withContext(Dispatchers.IO) {
            val list = current.listFiles() ?: return@withContext emptyList()
            list.filter { it.isDirectory && it.canRead() }
                .sortedWith(compareBy<File> { it.name.lowercase() })
        }
        loading = false
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.widthIn(min = 300.dp, max = 480.dp),
            shape = RoundedCornerShape(12.dp),
            color = c.overlay,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "解压到…",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = c.ink,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "会在所选文件夹里新建一个同名文件夹再解压。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (archiveDir != null && archiveDir.isDirectory) {
                        ArkeTextButton(text = "压缩包所在目录", onClick = { current = archiveDir })
                    }
                    if (internalRoot.isDirectory) {
                        ArkeTextButton(text = "内部存储", onClick = { current = internalRoot })
                    }
                    if (downloads.isDirectory) {
                        ArkeTextButton(text = "下载", onClick = { current = downloads })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { current.parentFile?.let { current = it } },
                        enabled = current.parentFile != null,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arke_arrow_up),
                            contentDescription = "上一级",
                            tint = if (current.parentFile != null) c.ink else c.disabled,
                        )
                    }
                    Text(
                        text = current.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 320.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = c.paper,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    when {
                        loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("正在读取…", style = MaterialTheme.typography.bodySmall, color = c.muted)
                        }

                        children.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("这里没有子文件夹", style = MaterialTheme.typography.bodySmall, color = c.muted)
                        }

                        else -> LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                            items(children, key = { it.absolutePath }) { dir ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { current = dir }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_arke_folder),
                                        contentDescription = null,
                                        tint = c.subtle,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.size(10.dp))
                                    Text(
                                        text = dir.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ArkeTextButton(text = "取消", onClick = onDismiss)
                    ArkePrimaryButton(
                        text = "解压到这里",
                        onClick = {
                            onPick(current)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}
