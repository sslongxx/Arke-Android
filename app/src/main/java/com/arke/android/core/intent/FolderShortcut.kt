package com.arke.android.core.intent

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.arke.android.MainActivity
import com.arke.android.R
import com.arke.android.core.files.FileNames
import java.io.File

/**
 * 把本机文件夹固定成桌面快捷方式。
 * 快捷方式用自定义 action + `arke://folder?path=…` 启动主界面，这样每个文件夹的 Intent
 * 彼此不同（系统按 action/data/component 区分快捷方式，不看 extras）。
 */
object FolderShortcut {
    const val ACTION_OPEN_FOLDER = "com.arke.android.action.OPEN_FOLDER"
    const val SCHEME = "arke"
    const val HOST_FOLDER = "folder"
    const val PARAM_PATH = "path"
    private const val ID_PREFIX = "folder:"

    fun shortcutId(path: String): String = ID_PREFIX + Integer.toHexString(path.hashCode())

    /** 点击快捷方式时启动主界面的 Intent。 */
    fun launchIntent(context: Context, path: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_FOLDER
            data = Uri.Builder()
                .scheme(SCHEME)
                .authority(HOST_FOLDER)
                .appendQueryParameter(PARAM_PATH, path)
                .build()
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }

    /** 请求桌面固定这个文件夹；桌面（launcher）不支持或拒绝时返回 false。 */
    fun requestPin(context: Context, folder: File, displayName: String): Boolean {
        val app = context.applicationContext
        val fallbackName = folder.name.ifEmpty { "文件夹" }
        val short = FileNames.shortcutLabel(displayName.ifBlank { fallbackName })
        val long = "Arke · " + FileNames.shortcutLabel(displayName.ifBlank { fallbackName }, 48)
        val info = ShortcutInfoCompat.Builder(app, shortcutId(folder.absolutePath))
            .setShortLabel(short)
            .setLongLabel(long)
            .setIcon(IconCompat.createWithResource(app, R.mipmap.ic_launcher))
            .setIntent(launchIntent(app, folder.absolutePath))
            .build()
        return runCatching { ShortcutManagerCompat.requestPinShortcut(app, info, null) }
            .getOrDefault(false)
    }
}
