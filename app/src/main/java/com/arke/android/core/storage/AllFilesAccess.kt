package com.arke.android.core.storage

import com.arke.android.core.files.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 「所有文件访问」权限（Android 11+ 的 MANAGE_EXTERNAL_STORAGE）。
 * Android 8–10 没有这个特殊权限，读公共存储用旧版的 READ_EXTERNAL_STORAGE 运行时权限。
 */
object AllFilesAccess {

    fun isGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
        }

    /** Android 8–10 需要申请的运行时权限（读 + 写公共存储）；Android 11+ 走系统设置页，返回空。 */
    fun legacyRuntimePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            emptyArray()
        } else {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            )
        }

    /** 跳转本应用的「所有文件访问权限」系统设置页（Android 11+）。 */
    fun settingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )

    /** 部分厂商 ROM 没有应用级入口时的兜底页。 */
    fun allFilesListIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
}
