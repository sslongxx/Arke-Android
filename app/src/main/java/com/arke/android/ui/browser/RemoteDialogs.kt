package com.arke.android.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.arke.android.core.remote.RemoteConnection
import com.arke.android.core.remote.RemoteProtocol
import com.arke.android.core.remote.RemoteUrls
import com.arke.android.nativebridge.NativeRemoteHostKey
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeDialog
import com.arke.android.ui.theme.ArkePrimaryButton
import com.arke.android.ui.theme.ArkeTextButton

/** 连接需要密码（或密码被服务器拒绝）时的输入框。 */
@Composable
internal fun RemotePasswordDialog(
    prompt: RemotePrompt.Password,
    onSubmit: (password: String, remember: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Arke.colors
    val connection = prompt.connection
    var password by remember(connection.id) { mutableStateOf("") }
    var remember by remember(connection.id) { mutableStateOf(connection.rememberPassword) }
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "登录「${connection.label}」",
        subtitle = prompt.message ?: "请输入密码",
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = "连接",
                onClick = { onSubmit(password, remember) },
            )
        },
    ) {
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            singleLine = true,
            label = { Text("密码") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { remember = !remember },
        ) {
            Checkbox(checked = remember, onCheckedChange = { remember = it })
            Text(
                text = "记住密码（用系统密钥库加密保存）",
                style = MaterialTheme.typography.bodySmall,
                color = c.ink,
            )
        }
    }
}

/** 首次连接的主机指纹确认；指纹变化时给出中间人攻击警示。 */
@Composable
internal fun RemoteHostKeyDialog(
    prompt: RemotePrompt.HostKey,
    onTrust: (NativeRemoteHostKey) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Arke.colors
    val key = prompt.hostKey
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = if (prompt.changed) "主机指纹已变化" else "确认主机指纹",
        subtitle = if (prompt.changed) {
            "服务器「${prompt.connection.host}」出示的指纹与之前保存的不同。如果这不是你刚更换过密钥的服务器，应立即取消连接。"
        } else {
            "这是第一次连接到「${prompt.connection.host}」。请核对下面的指纹与服务器管理员提供的一致后再继续。"
        },
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = if (prompt.changed) "仍然信任" else "信任并继续",
                danger = prompt.changed,
                onClick = { onTrust(key) },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("主机：${key.host}", style = MaterialTheme.typography.bodySmall, color = c.ink)
            Text("算法：${key.algorithm}", style = MaterialTheme.typography.bodySmall, color = c.ink)
            Text("指纹：", style = MaterialTheme.typography.labelMedium, color = c.muted)
            Text(
                text = key.fingerprint,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = if (prompt.changed) c.danger else c.ink,
            )
        }
    }
}

/** FTP / 纯 HTTP 的明文连接确认。 */
@Composable
internal fun RemoteInsecureDialog(
    prompt: RemotePrompt.Insecure,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Arke.colors
    val connection = prompt.connection
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "允许明文连接？",
        subtitle = "「${connection.label}」使用${connection.protocol.label}，密码和文件内容会以未加密的方式在网络上传输，可能被同一网络中的其他人看到。",
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(text = "仍然连接", danger = true, onClick = onAllow)
        },
    ) {
        Text(
            text = "只有在信任的网络（例如家里的局域网）里才建议这样做；能选 SFTP 或 WebDAV（HTTPS）时请优先改用加密协议。",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
        )
    }
}

/** 网络位置管理：列出已保存的连接，可添加、编辑、删除。 */
@Composable
internal fun RemoteManagerDialog(
    connections: List<RemoteConnection>,
    onAdd: () -> Unit,
    onEdit: (RemoteConnection) -> Unit,
    onDelete: (RemoteConnection) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Arke.colors
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "网络位置",
        subtitle = "SFTP（SSH 文件传输）· WebDAV（HTTPS / HTTP）· FTP。连接列表与密码只保存在这台设备上。",
        buttons = {
            ArkeTextButton(text = "关闭", onClick = onDismiss)
            ArkePrimaryButton(text = "添加连接", onClick = onAdd)
        },
    ) {
        if (connections.isEmpty()) {
            Text(
                text = "还没有网络位置。点「添加连接」填写服务器地址、用户名和起始文件夹即可访问。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        } else {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                connections.forEach { connection ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = connection.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = c.ink,
                            )
                            Text(
                                text = connection.subtitle + connection.rootUrl.substringAfter(RemoteUrls.origin(connection.rootUrl)),
                                style = MaterialTheme.typography.labelSmall,
                                color = c.muted,
                                maxLines = 1,
                            )
                        }
                        ArkeTextButton(text = "编辑", onClick = { onEdit(connection) })
                        ArkeTextButton(text = "删除", danger = true, onClick = { onDelete(connection) })
                    }
                }
            }
        }
    }
}

/** 添加 / 编辑一个连接。密码只在本次保存时使用（留空表示不修改已保存的密码）。 */
@Composable
internal fun RemoteEditDialog(
    initial: RemoteConnection?,
    onDismiss: () -> Unit,
    onConfirm: (RemoteConnection, String?) -> Unit,
) {
    val c = Arke.colors
    var label by remember(initial?.id) { mutableStateOf(initial?.label.orEmpty()) }
    var protocol by remember(initial?.id) { mutableStateOf(initial?.protocol ?: RemoteProtocol.SFTP) }
    var host by remember(initial?.id) { mutableStateOf(initial?.host.orEmpty()) }
    var portText by remember(initial?.id) {
        mutableStateOf((initial?.port ?: protocol.defaultPort).toString())
    }
    var user by remember(initial?.id) { mutableStateOf(initial?.user.orEmpty()) }
    var password by remember(initial?.id) { mutableStateOf("") }
    var path by remember(initial?.id) { mutableStateOf(initial?.path ?: "/") }
    var remember by remember(initial?.id) { mutableStateOf(initial?.rememberPassword ?: false) }

    val port = portText.toIntOrNull()
    val hostOk = host.trim().isNotEmpty() && !host.any { it.isWhitespace() || it == '/' }
    val portOk = port != null && port in 1..65535
    val canSave = hostOk && portOk

    ArkeDialog(
        onDismissRequest = onDismiss,
        title = if (initial == null) "添加网络位置" else "编辑网络位置",
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = "保存",
                enabled = canSave,
                onClick = {
                    val scheme = protocol.scheme
                    val cleanHost = host.trim()
                    val connection = RemoteConnection(
                        id = initial?.id.orEmpty(),
                        label = label.trim().ifEmpty { cleanHost },
                        protocol = protocol,
                        host = cleanHost,
                        port = port ?: protocol.defaultPort,
                        user = user.trim(),
                        path = RemoteUrls.normalize(path.trim().ifEmpty { "/" }),
                        allowInsecure = initial?.allowInsecure ?: false,
                        rememberPassword = remember,
                    )
                    onConfirm(connection, password.ifEmpty { null })
                },
            )
        },
    ) {
        Column(
            modifier = Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                singleLine = true,
                label = { Text("名称（可留空，默认用主机名）") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RemoteProtocol.entries.forEach { item ->
                    FilterChip(
                        selected = protocol == item,
                        onClick = {
                            if (protocol != item) {
                                // 端口还是旧协议默认值时，跟着切到新协议默认端口
                                if (portText.toIntOrNull() == protocol.defaultPort || portText.isEmpty()) {
                                    portText = item.defaultPort.toString()
                                }
                                protocol = item
                            }
                        },
                        label = { Text(item.label.replace("（", " ").replace("）", "")) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Transparent,
                            selectedContainerColor = c.signalWash,
                        ),
                    )
                }
            }
            if (protocol.needsInsecureConfirm) {
                Text(
                    text = "${protocol.label} 不加密传输，保存后连接时还会再确认一次。",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.danger,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.trim() },
                    singleLine = true,
                    isError = host.isNotEmpty() && !hostOk,
                    label = { Text("主机（域名或 IP）") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { value -> portText = value.filter { it.isDigit() }.take(5) },
                    singleLine = true,
                    isError = portText.isNotEmpty() && !portOk,
                    label = { Text("端口") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.45f),
                )
            }
            OutlinedTextField(
                value = user,
                onValueChange = { user = it.trim() },
                singleLine = true,
                label = { Text("用户名（匿名 FTP 可留空）") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                singleLine = true,
                label = {
                    Text(
                        if (initial?.rememberPassword == true) "密码（留空则保持已保存的密码）"
                        else "密码（可留空，连接时再输入）",
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { remember = !remember },
            ) {
                Checkbox(checked = remember, onCheckedChange = { remember = it })
                Text(
                    text = "记住密码（用系统密钥库加密保存）",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.ink,
                )
            }
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                singleLine = true,
                label = { Text("起始文件夹（默认 /）") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
