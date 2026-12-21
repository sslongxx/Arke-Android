package com.arke.android.core.media

import com.arke.android.core.files.FileKind
import com.arke.android.core.files.fileKindOf
import com.arke.android.core.files.isImageFile
import com.arke.android.core.files.isVideoFile
import com.arke.android.core.storage.LocalNode
import com.arke.android.core.storage.RemoteNode
import com.arke.android.core.storage.SafNode
import com.arke.android.core.storage.StorageNode
import java.nio.ByteBuffer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 缩略图与预览解码：
 * - 图片：采样解码 + EXIF 方向修正；
 * - 视频：取一帧（MediaMetadataRetriever）；
 * - PDF：渲染首页（PdfRenderer）；
 * - 文件夹：取内部前几张图片拼成四宫格。
 * 结果进内存 LRU 缓存；预览页按最大边采样后单独解码，不写缩略图缓存。
 */
object Thumbnails {
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** 照片视图用的宽高比缓存（宽/高）。 */
    private val ratios = object : LruCache<String, Float>(512) {}

    @Volatile
    private var appContext: Context? = null

    /** 视频帧与 PDF 需要 Context 解析 SAF 文档，启动时由 ViewModel 调用一次。 */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun peek(node: StorageNode): Bitmap? = cache.get(node.key)

    fun peekAspectRatio(node: StorageNode): Float? = ratios.get(node.key)

    /**
     * 列表 / 网格 / 照片视图共用的缩略图入口：按种类分派到图片解码、视频帧、PDF 首页或文件夹拼图。
     * 解码失败返回 null，调用方显示占位图标。
     */
    suspend fun loadThumbnail(node: StorageNode, targetPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(node.key)?.let { return@withContext it }
        val bitmap = runCatching {
            when {
                node.isDirectory -> folderComposite(node, targetPx)
                isImageFile(node.name) -> decode(node, targetPx)
                isVideoFile(node.name) -> videoFrame(node, targetPx)
                fileKindOf(node.name) == FileKind.PDF -> pdfFirstPage(node, targetPx)
                else -> null
            }
        }.getOrNull() ?: return@withContext null
        cache.put(node.key, bitmap)
        bitmap
    }

    /** 照片视图需要的宽高比（宽/高，已按显示方向修正）；取不到返回 null。 */
    suspend fun aspectRatio(node: StorageNode): Float? = withContext(Dispatchers.IO) {
        ratios.get(node.key)?.let { return@withContext it }
        val ratio = runCatching {
            when {
                isImageFile(node.name) -> imageRatio(node)
                isVideoFile(node.name) -> videoRatio(node)
                else -> null
            }
        }.getOrNull()?.coerceIn(0.45f, 2.2f)
        if (ratio != null) ratios.put(node.key, ratio)
        ratio
    }

    /** 预览用解码：按最大边采样，不写缩略图缓存，避免把大图常驻在列表缓存里。 */
    suspend fun decode(node: StorageNode, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // 只读尺寸时 decodeStream 恒返回 null（只填 outWidth/outHeight），不能拿返回值判断成败
            node.openInput()?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                // 头信息解析失败（如系统 BitmapFactory 不认识的格式），换 ImageDecoder 再试
                return@runCatching decodeWithImageDecoder(node, maxSide)
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            }
            val decoded = node.openInput()?.use { BitmapFactory.decodeStream(it, null, options) }
            if (decoded != null) applyOrientation(node, decoded) else decodeWithImageDecoder(node, maxSide)
        }.getOrNull()
    }

    /**
     * 系统 ImageDecoder 兜底（Android 9+）：比 BitmapFactory 多支持 HEIC/AVIF 等，
     * 并且会自动按 EXIF 方向摆正、直接在采样尺寸上解码，所以这里不再补旋转。
     */
    private fun decodeWithImageDecoder(node: StorageNode, maxSide: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            val source = when (node) {
                is LocalNode -> ImageDecoder.createSource(node.file)
                is SafNode -> {
                    val resolver = appContext?.contentResolver ?: return null
                    ImageDecoder.createSource(resolver, node.doc.uri)
                }

                is RemoteNode -> {
                    val size = node.sizeBytes
                    if (size != null && size > 64L * 1024 * 1024) return null
                    val bytes = node.openInput()?.use { it.readBytes() } ?: return null
                    ImageDecoder.createSource(ByteBuffer.wrap(bytes))
                }
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val maxDim = maxOf(width, height)
                if (maxDim > maxSide && maxDim > 0) {
                    val scale = maxSide.toFloat() / maxDim
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        }.getOrNull()
    }

    private fun sampleSize(width: Int, height: Int, target: Int): Int {
        val maxDim = maxOf(width, height)
        var sample = 1
        while (maxDim / (sample * 2) >= target) sample *= 2
        return sample
    }

    private fun openOrientation(node: StorageNode): Int = runCatching {
        node.openInput()?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    /** 手机照片常带 EXIF 方向；BitmapFactory 不会自动旋转，这里补上。 */
    private fun applyOrientation(node: StorageNode, bitmap: Bitmap): Bitmap {
        val orientation = openOrientation(node)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }

            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun imageRatio(node: StorageNode): Float? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // 同样：只读尺寸时 decodeStream 返回 null 是正常现象，不能把它当作打开失败
        node.openInput()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            val fallback = decodeWithImageDecoder(node, 64) ?: return null
            return fallback.width.toFloat() / fallback.height
        }
        var width = bounds.outWidth
        var height = bounds.outHeight
        val swapped = when (openOrientation(node)) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
            -> true

            else -> false
        }
        if (swapped) {
            val t = width
            width = height
            height = t
        }
        return width.toFloat() / height
    }

    /** 打开可随机读取的文件描述符：本机路径直接开，SAF 走 ContentResolver。 */
    private fun openPfd(node: StorageNode): ParcelFileDescriptor? = runCatching {
        when (node) {
            is LocalNode -> ParcelFileDescriptor.open(node.file, ParcelFileDescriptor.MODE_READ_ONLY)
            is SafNode -> appContext?.contentResolver?.openFileDescriptor(node.doc.uri, "r")
            is RemoteNode -> ParcelFileDescriptor.open(node.cachedFile(), ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }.getOrNull()

    private fun metadataOf(retriever: MediaMetadataRetriever): Triple<Int, Int, Int> {
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        return Triple(width, height, rotation)
    }

    private fun videoRatio(node: StorageNode): Float? {
        val pfd = openPfd(node) ?: return null
        val retriever = MediaMetadataRetriever()
        return pfd.use { fd ->
            try {
                retriever.setDataSource(fd.fileDescriptor)
                val (width, height, rotation) = metadataOf(retriever)
                if (width <= 0 || height <= 0) return@use null
                if (rotation % 180 != 0) height.toFloat() / width else width.toFloat() / height
            } catch (t: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    /** 视频缩略图：取首个同步帧，按显示方向旋转并缩小到缩略图尺寸。 */
    private fun videoFrame(node: StorageNode, targetPx: Int): Bitmap? {
        val pfd = openPfd(node) ?: return null
        val retriever = MediaMetadataRetriever()
        return pfd.use { fd ->
            try {
                retriever.setDataSource(fd.fileDescriptor)
                val edge = targetPx * 2
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, edge, edge)
                } else {
                    retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } ?: return@use null
                val (metaW, metaH, rotation) = metadataOf(retriever)
                var bitmap = frame
                // 新系统可能已经把帧转正：只有帧的横竖方向仍与元数据的原始方向一致时才需要补旋转
                if (rotation % 180 != 0 && metaW > 0 && metaH > 0 &&
                    (bitmap.width > bitmap.height) == (metaW >= metaH)
                ) {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    bitmap = runCatching {
                        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    }.getOrDefault(bitmap)
                }
                val maxSide = maxOf(bitmap.width, bitmap.height)
                if (maxSide > targetPx) {
                    val scale = targetPx.toFloat() / maxSide
                    val scaled = Bitmap.createScaledBitmap(
                        bitmap,
                        maxOf(1, (bitmap.width * scale).toInt()),
                        maxOf(1, (bitmap.height * scale).toInt()),
                        true,
                    )
                    if (scaled !== bitmap) bitmap.recycle()
                    bitmap = scaled
                }
                bitmap
            } catch (t: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    /** PDF 首页缩略图：白底渲染第一页，加密或损坏的 PDF 返回 null。 */
    private fun pdfFirstPage(node: StorageNode, targetPx: Int): Bitmap? {
        val pfd = openPfd(node) ?: return null
        return pfd.use { fd ->
            var renderer: PdfRenderer? = null
            try {
                renderer = PdfRenderer(fd)
                if (renderer.pageCount <= 0) return@use null
                val page = renderer.openPage(0)
                try {
                    if (page.width <= 0 || page.height <= 0) return@use null
                    val width = targetPx
                    val height = maxOf(1, (width.toFloat() * page.height / page.width).toInt())
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                } finally {
                    page.close()
                }
            } catch (t: Throwable) {
                null
            } finally {
                runCatching { renderer?.close() }
            }
        }
    }

    /** 文件夹缩略图：取里面前 4 张图片，1 张直接返回，2–4 张拼成四宫格。 */
    private suspend fun folderComposite(node: StorageNode, targetPx: Int): Bitmap? {
        val images = runCatching { node.list(showHidden = false) }
            .getOrNull()
            .orEmpty()
            .filter { !it.isDirectory && isImageFile(it.name) }
            .take(4)
        if (images.isEmpty()) return null
        val thumbs = images.mapNotNull { child ->
            runCatching { decode(child, targetPx) }.getOrNull()
        }

        if (thumbs.isEmpty()) return null
        if (thumbs.size == 1) return thumbs[0]
        val size = targetPx * 2
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.TRANSPARENT)
        val gap = maxOf(1, (size * 0.04f).toInt())
        val cell = (size - gap) / 2
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        thumbs.forEachIndexed { index, bitmap ->
            val left = (index % 2) * (cell + gap)
            val top = (index / 2) * (cell + gap)
            drawCenterCrop(canvas, bitmap, left, top, cell, cell, paint)
        }
        return out
    }

    private fun drawCenterCrop(
        canvas: Canvas,
        bitmap: Bitmap,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        paint: Paint,
    ) {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return
        val scale = maxOf(width.toFloat() / bw, height.toFloat() / bh)
        val sw = (width / scale).toInt().coerceIn(1, bw)
        val sh = (height / scale).toInt().coerceIn(1, bh)
        val sx = (bw - sw) / 2
        val sy = (bh - sh) / 2
        canvas.drawBitmap(
            bitmap,
            Rect(sx, sy, sx + sw, sy + sh),
            Rect(left, top, left + width, top + height),
            paint,
        )
    }
}
