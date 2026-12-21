package com.arke.android.core.intent

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.arke.android.core.files.FileNames
import com.arke.android.core.storage.AllFilesAccess
import java.io.File

/** 接收外部分享 / 「用 Arke 打开」时保存文件的目标文件夹。 */
data class ReceiveTarget(val dir: File, val label: String, val isPublic: Boolean)

/** 外部文件 URI 的元信息（展示名、大小、是否目录）。 */
data class UriMeta(val name: String?, val size: Long?, val isDirectory: Boolean)

/** 接收目录与外部 URI 元信息查询。 */
object ReceiveStore {
    const val PUBLIC_FOLDER = "Arke"

    /**
     * 已授予「所有文件访问」时存到公共的「下载/Arke」；
     * 否则退回应用专属外部目录（Android/data/…/files/Arke），不需要任何权限。
     */
    @Suppress("DEPRECATION")
    fun resolve(context: Context): ReceiveTarget {
        if (AllFilesAccess.isGranted(context)) {
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(downloads, PUBLIC_FOLDER)
            if (dir.isDirectory || dir.mkdirs()) {
                return ReceiveTarget(dir, "下载/$PUBLIC_FOLDER", isPublic = true)
            }
        }
        val app = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(app, PUBLIC_FOLDER).apply { mkdirs() }
        return ReceiveTarget(dir, "Arke 专属目录", isPublic = false)
    }

    /** 查询 `content://` 的展示名与大小；顺带识别目录 URI，没有扩展名时按 MIME 补上。 */
    fun query(context: Context, uri: Uri): UriMeta {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = uri.path?.let { File(it) }
            return UriMeta(
                name = file?.name,
                size = if (file?.isFile == true) file.length() else null,
                isDirectory = file?.isDirectory == true,
            )
        }
        var name: String? = null
        var size: Long? = null
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            return UriMeta(name ?: uri.lastPathSegment, null, isDirectory = true)
        }
        if (name == null) {
            name = runCatching { DocumentFile.fromSingleUri(context, uri)?.name }.getOrNull()
        }
        val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        name = name?.let { FileNames.appendExtension(it, ext) }
        return UriMeta(name, size, isDirectory = false)
    }
}
