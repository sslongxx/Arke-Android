package com.arke.android.core.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * 记住的密码用 Android Keystore 里的 AES-256-GCM 密钥加密后存进 SharedPreferences；
 * Keystore 不可用时静默降级为不保存（下次连接时再问密码）。
 */
internal object RemoteSecrets {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "arke_remote_secrets"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    fun seal(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(cipher.iv + data, Base64.NO_WRAP)
    }.getOrNull()

    fun open(sealed: String): String? = runCatching {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        if (raw.size <= IV_BYTES) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, IV_BYTES)))
        String(cipher.doFinal(raw.copyOfRange(IV_BYTES, raw.size)), Charsets.UTF_8)
    }.getOrNull()
}

/**
 * 网络位置连接的持久化（SharedPreferences `arke_remotes`）：连接列表只存协议 / 主机 / 用户 /
 * 起始路径等元数据；密码单独加密存放（只有勾了「记住密码」才会保存）。
 */
class RemoteStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("arke_remotes", Context.MODE_PRIVATE)
    private val secretPrefs = app.getSharedPreferences("arke_remote_secrets", Context.MODE_PRIVATE)

    @Volatile
    private var cached: List<RemoteConnection> = emptyList()

    init {
        cached = decode(prefs.getString(KEY_CONNECTIONS, null))
    }

    fun connections(): List<RemoteConnection> = cached

    fun findById(id: String): RemoteConnection? = cached.firstOrNull { it.id == id }

    /** 按服务器来源（协议 + 用户 + 主机 + 端口）找连接，用于给远程根目录起展示名。 */
    fun findByOrigin(origin: String): RemoteConnection? =
        cached.firstOrNull { RemoteUrls.origin(it.rootUrl) == origin }

    fun newId(): String = UUID.randomUUID().toString()

    /** 新增或更新连接；[password] 非空时按 [remember] 决定是否加密保存，为 null 时不动已存密码。 */
    @Synchronized
    fun save(connection: RemoteConnection, password: String? = null) {
        val next = cached.filterNot { it.id == connection.id } + connection
        cached = next
        prefs.edit().putString(KEY_CONNECTIONS, encode(next)).apply()
        if (password != null) {
            if (connection.rememberPassword && password.isNotEmpty()) {
                val sealed = RemoteSecrets.seal(password)
                if (sealed != null) {
                    secretPrefs.edit().putString(connection.id, sealed).apply()
                } else {
                    secretPrefs.edit().remove(connection.id).apply()
                }
            } else {
                secretPrefs.edit().remove(connection.id).apply()
            }
        } else if (!connection.rememberPassword) {
            secretPrefs.edit().remove(connection.id).apply()
        }
    }

    @Synchronized
    fun remove(id: String) {
        cached = cached.filterNot { it.id == id }
        prefs.edit().putString(KEY_CONNECTIONS, encode(cached)).apply()
        secretPrefs.edit().remove(id).apply()
    }

    /** 取出保存的密码；没保存或解密失败返回 null。 */
    fun password(id: String): String? {
        val sealed = secretPrefs.getString(id, null) ?: return null
        return RemoteSecrets.open(sealed)
    }

    private fun encode(list: List<RemoteConnection>): String {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        return arr.toString()
    }

    private fun decode(raw: String?): List<RemoteConnection> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    RemoteConnection.fromJson(arr.optJSONObject(i))?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val KEY_CONNECTIONS = "connections"
    }
}
