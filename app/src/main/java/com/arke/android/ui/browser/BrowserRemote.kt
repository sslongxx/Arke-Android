package com.arke.android.ui.browser

import androidx.lifecycle.viewModelScope
import com.arke.android.core.remote.RemoteClient
import com.arke.android.core.remote.RemoteConnection
import com.arke.android.core.remote.RemoteException
import com.arke.android.core.remote.RemoteUrls
import com.arke.android.core.storage.Place
import com.arke.android.core.storage.RemoteNode
import com.arke.android.nativebridge.ArkeNative
import com.arke.android.nativebridge.NativeRemoteHostKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 需要用户在弹框里回答的网络连接问题：密码、主机指纹、明文传输确认。 */
sealed interface RemotePrompt {
    val connection: RemoteConnection

    data class Password(
        override val connection: RemoteConnection,
        val message: String?,
    ) : RemotePrompt

    data class HostKey(
        override val connection: RemoteConnection,
        val hostKey: NativeRemoteHostKey,
        val changed: Boolean,
    ) : RemotePrompt

    data class Insecure(override val connection: RemoteConnection) : RemotePrompt
}

/** 需要登录 / 首次连接确认的错误码：遇到这些时弹框而不是只显示错误文字。 */
internal fun RemoteException.needsPrompt(): Boolean = code in setOf(
    "needs_login",
    "login_failed",
    "host_unknown",
    "host_changed",
    "insecure",
)

/** 连接成功（或用户取消）后要重试的列目录动作。 */
private var pendingRemoteRetry: (() -> Unit)? = null

/** 目录加载失败：如果是远程连接需要登录 / 确认，就自动发起连接（有保存的密码会静默登录）。 */
internal fun BrowserViewModel.handleRemoteFailure(error: Throwable, place: Place.Folder?) {
    if (error !is RemoteException || !error.needsPrompt()) return
    val url = (place?.node as? RemoteNode)?.url ?: return
    val connection = repo.remoteStore.findByOrigin(RemoteUrls.origin(url))
    if (connection == null) {
        _state.update {
            it.copy(message = "这个网络地址还没有保存连接，请先在「设置 → 工具 → 网络位置」里添加", canUndo = false)
        }
        return
    }
    beginRemoteConnect(connection) { refreshActiveTab() }
}

/** 发起连接（优先用已保存的密码）；结果可能是成功、或弹出密码 / 指纹 / 明文确认。 */
internal fun BrowserViewModel.beginRemoteConnect(connection: RemoteConnection, retry: () -> Unit) {
    pendingRemoteRetry = retry
    attemptRemoteConnect(connection, passwordOverride = null)
}

private fun BrowserViewModel.attemptRemoteConnect(connection: RemoteConnection, passwordOverride: String?) {
    viewModelScope.launch {
        val password = passwordOverride ?: repo.remoteStore.password(connection.id)
        val result = withContext(Dispatchers.IO) { RemoteClient.connect(connection, password) }
        when {
            result.ok -> {
                if (passwordOverride != null && connection.rememberPassword) {
                    repo.remoteStore.save(connection, passwordOverride)
                    _state.update { it.copy(remoteConnections = repo.remoteStore.connections()) }
                }
                _state.update { it.copy(remotePrompt = null) }
                val retry = pendingRemoteRetry
                pendingRemoteRetry = null
                retry?.invoke()
            }

            result.errorCode == "host_unknown" || result.errorCode == "host_changed" -> {
                val key = result.hostKey
                if (key == null) {
                    failRemoteConnect(result.error ?: "无法确认主机指纹")
                } else {
                    _state.update {
                        it.copy(
                            remotePrompt = RemotePrompt.HostKey(
                                connection = connection,
                                hostKey = key,
                                changed = result.errorCode == "host_changed",
                            ),
                        )
                    }
                }
            }

            result.errorCode == "insecure" -> {
                _state.update { it.copy(remotePrompt = RemotePrompt.Insecure(connection)) }
            }

            result.errorCode == "login_failed" || result.errorCode == "needs_login" -> {
                val message = if (passwordOverride != null) "密码不正确，请重试" else result.error
                _state.update { it.copy(remotePrompt = RemotePrompt.Password(connection, message)) }
            }

            else -> failRemoteConnect(result.error ?: "连接失败")
        }
    }
}

private fun BrowserViewModel.failRemoteConnect(message: String) {
    pendingRemoteRetry = null
    _state.update { it.copy(remotePrompt = null, message = message, canUndo = false) }
}

/** 关闭当前弹框并放弃这次重试。 */
fun BrowserViewModel.dismissRemotePrompt() {
    pendingRemoteRetry = null
    _state.update { it.copy(remotePrompt = null) }
}

/** 密码弹框提交：按「记住密码」保存或清除，然后用这次输入的密码重连。 */
fun BrowserViewModel.submitRemotePassword(password: String, remember: Boolean) {
    val prompt = _state.value.remotePrompt as? RemotePrompt.Password ?: return
    val connection = prompt.connection.copy(rememberPassword = remember)
    if (remember != prompt.connection.rememberPassword) {
        repo.remoteStore.save(connection, null)
        _state.update { it.copy(remoteConnections = repo.remoteStore.connections()) }
    }
    attemptRemoteConnect(connection, passwordOverride = password)
}

/** 用户确认信任主机指纹：写入 known_hosts 后重新连接。 */
fun BrowserViewModel.trustRemoteHostKey(hostKey: NativeRemoteHostKey) {
    val prompt = _state.value.remotePrompt as? RemotePrompt.HostKey ?: return
    viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { ArkeNative.remoteTrustHostKey(hostKey) }
        if (result.ok) {
            attemptRemoteConnect(prompt.connection, passwordOverride = null)
        } else {
            failRemoteConnect(result.error ?: "无法保存主机指纹")
        }
    }
}

/** 用户确认允许明文传输（FTP / 纯 HTTP）：记住该连接的设置后重新连接。 */
fun BrowserViewModel.allowRemoteInsecure() {
    val prompt = _state.value.remotePrompt as? RemotePrompt.Insecure ?: return
    val connection = prompt.connection.copy(allowInsecure = true)
    repo.remoteStore.save(connection, null)
    _state.update { it.copy(remoteConnections = repo.remoteStore.connections()) }
    attemptRemoteConnect(connection, passwordOverride = null)
}

// ───────────── 连接管理 ─────────────

/** 新增或更新一个连接；[password] 为空表示不改动已保存的密码。 */
fun BrowserViewModel.saveRemoteConnection(connection: RemoteConnection, password: String?) {
    val id = connection.id.ifEmpty { repo.remoteStore.newId() }
    val previous = repo.remoteStore.findById(id)
    val next = connection.copy(id = id)
    // 协议 / 地址 / 用户名变了：断开旧会话，下次进入时重新登录
    if (previous != null && previous.rootUrl != next.rootUrl) {
        runCatching { ArkeNative.remoteDisconnect(previous.origin) }
    }
    val pass = password?.takeIf { it.isNotEmpty() }
    repo.remoteStore.save(next, pass)
    _state.update {
        it.copy(
            remoteConnections = repo.remoteStore.connections(),
            message = "已保存网络位置「${next.label}」",
            canUndo = false,
        )
    }
    refreshVolumePlaces()
}

fun BrowserViewModel.removeRemoteConnection(connection: RemoteConnection) {
    repo.remoteStore.remove(connection.id)
    runCatching { ArkeNative.remoteDisconnect(connection.origin) }
    _state.update {
        it.copy(
            remoteConnections = repo.remoteStore.connections(),
            message = "已移除网络位置「${connection.label}」",
            canUndo = false,
        )
    }
    refreshVolumePlaces()
}

/** 断开某个连接的会话（保留已保存的连接配置）。 */
fun BrowserViewModel.disconnectRemote(connection: RemoteConnection) {
    runCatching { ArkeNative.remoteDisconnect(connection.origin) }
    _state.update { it.copy(message = "已断开「${connection.label}」", canUndo = false) }
}
