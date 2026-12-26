package com.lx.manager.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.lx.manager.R
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 背景图：内置一张默认图（resources 里的 wallpaper_default），也支持自定义图片；
 * 自定义图选择后复制到应用私有目录（不依赖外部 URI 授权，也不会上传）。
 * 解码时按最大边降采样，避免把整张原图读进内存。
 */
object Wallpaper {
    private const val DIR_NAME = "wallpaper"
    private const val MAX_SIDE = 1800

    fun dir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }

    /** 复制所选图片进私有目录并校验能否解码；成功返回新文件绝对路径，失败返回 null。 */
    suspend fun import(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val dir = dir(app)
        val target = File(dir, "wallpaper_${System.currentTimeMillis()}.img")
        val temp = File(dir, "tmp_${System.currentTimeMillis()}.part")
        try {
            val input = app.contentResolver.openInputStream(uri) ?: return@withContext null
            input.use { src -> FileOutputStream(temp).use { dst -> src.copyTo(dst) } }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target.absolutePath
        } catch (t: Throwable) {
            runCatching { temp.delete() }
            runCatching { target.delete() }
            null
        }
    }

    /** 删除私有目录里的旧背景图；只处理本应用 wallpaper 目录下的文件。 */
    fun delete(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val dir = dir(context).canonicalFile
            val file = File(path).canonicalFile
            if (file.parentFile == dir) file.delete()
        }
    }

    /** 内置默认背景（未设置自定义图片，或自定义图片读取失败时使用）。 */
    fun loadDefaultBitmap(context: Context): Bitmap? =
        runCatching { BitmapFactory.decodeResource(context.applicationContext.resources, R.drawable.wallpaper_default) }
            .getOrNull()

    /** 读入并降采样为位图；文件不存在或损坏时返回 null。 */
    suspend fun loadBitmap(context: Context, path: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext null
        val file = File(path)
        if (!file.isFile) return@withContext null
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / sample > MAX_SIDE || bounds.outHeight / sample > MAX_SIDE) {
                sample *= 2
            }
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
}
