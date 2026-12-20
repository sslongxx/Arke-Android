package com.arke.android.ui.preview.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.SparseArray

/**
 * 「页面总览」缩略图网格的纯几何（移植自轻阅 PageOverviewGeometry）。
 *
 * 坐标系：视图坐标 (x, y)，原点左上；顶部 [0, headerH) 是标题栏，不参与滚动；
 * 网格内容坐标 cy = (y - headerH) + scrollY；
 * 每格 = 卡片(cellW × cellH) + 下方页码(labelH)；行高 rowH = cellH + labelH + gapY。
 */
class PdfOverviewGeometry(
    val width: Float,
    val height: Float,
    val headerH: Float,
    val padH: Float,
    val padTop: Float,
    val padBottom: Float,
    val gapX: Float,
    val gapY: Float,
    val labelH: Float,
    aspect: Float,
    minCellPx: Float,
) {
    val columns: Int
    val cellW: Float
    val cellH: Float
    val rowH: Float

    init {
        val usable = maxOf(1f, width - 2 * padH)
        columns = columnsFor(usable, gapX, minCellPx)
        cellW = maxOf(1f, (usable - (columns - 1) * gapX) / columns)
        cellH = maxOf(1f, cellW * (if (aspect > 0.05f) aspect else 1.414f))
        rowH = cellH + labelH + gapY
    }

    private fun rowCount(pageCount: Int): Int =
        if (pageCount <= 0) 0 else (pageCount + columns - 1) / columns

    fun contentHeight(pageCount: Int): Float {
        val r = rowCount(pageCount)
        if (r <= 0) return padTop + padBottom
        return padTop + r * rowH - gapY + padBottom
    }

    fun maxScroll(pageCount: Int): Float {
        val viewport = maxOf(0f, height - headerH)
        return maxOf(0f, contentHeight(pageCount) - viewport)
    }

    fun clampScroll(scrollY: Float, pageCount: Int): Float {
        if (scrollY < 0f) return 0f
        val max = maxScroll(pageCount)
        return if (scrollY > max) max else scrollY
    }

    private fun rowTop(row: Int): Float = padTop + row * rowH

    fun cellLeft(index: Int): Float {
        val col = index % columns
        return padH + col * (cellW + gapX)
    }

    /** 第 index 页卡片的顶边（内容坐标：屏幕上要再减 scrollY 加 headerH）。 */
    fun cellTop(index: Int): Float = rowTop(index / columns)

    fun rowAtContentY(cy: Float): Int {
        if (rowH <= 0f) return 0
        return kotlin.math.floor((cy - padTop) / rowH).toInt()
    }

    /** 点 (x, y) 命中第几页；-1 = 没命中。卡片和它下面的页码都算命中。 */
    fun indexAt(x: Float, y: Float, scrollY: Float, pageCount: Int): Int {
        if (pageCount <= 0 || x < 0f || x > width || y < headerH || y > height) return -1
        val cy = (y - headerH) + scrollY
        val row = rowAtContentY(cy)
        if (row < 0) return -1
        val withinRow = cy - rowTop(row)
        if (withinRow < 0f || withinRow > cellH + labelH) return -1
        val col = kotlin.math.floor((x - padH) / (cellW + gapX)).toInt()
        if (col < 0 || col >= columns) return -1
        val withinCol = x - (padH + col * (cellW + gapX))
        if (withinCol > cellW) return -1
        val index = row * columns + col
        return if (index < pageCount) index else -1
    }

    fun firstVisibleIndex(scrollY: Float, pageCount: Int): Int {
        if (pageCount <= 0) return -1
        var row = rowAtContentY(scrollY)
        if (row < 0) row = 0
        return minOf(row * columns, pageCount - 1)
    }

    fun lastVisibleIndex(scrollY: Float, pageCount: Int): Int {
        if (pageCount <= 0) return -1
        val viewport = maxOf(0f, height - headerH)
        var row = rowAtContentY(scrollY + viewport)
        if (row < 0) row = 0
        return minOf((row + 1) * columns - 1, pageCount - 1)
    }

    /** 打开总览时把「当前页」滚到中间附近。 */
    fun scrollForIndex(index: Int, pageCount: Int): Float {
        if (pageCount <= 0) return 0f
        val viewport = maxOf(0f, height - headerH)
        val target = cellTop(index) - (viewport - rowH) / 2f
        return clampScroll(target, pageCount)
    }

    companion object {
        /** 可用宽度能放几列；夹在 [1, 5]。 */
        fun columnsFor(usable: Float, gapX: Float, minCellPx: Float): Int {
            if (minCellPx <= 0f) return 3
            var c = ((usable + gapX) / (minCellPx + gapX)).toInt()
            if (c < 1) c = 1
            if (c > 5) c = 5
            return c
        }
    }
}

/** 「页面总览」的绘制：标题栏 + 缩略图网格 + 页码 + 当前页标记（移植自轻阅 PageOverviewPainter）。 */
class PdfOverviewPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val ring = RectF()
    private val clip = Path()

    init {
        stroke.style = Paint.Style.STROKE
        text.typeface = Typeface.DEFAULT
    }

    fun draw(
        canvas: Canvas,
        g: PdfOverviewGeometry,
        scrollY: Float,
        pageCount: Int,
        currentPage: Int,
        night: Boolean,
        density: Float,
        thumb: (Int) -> Bitmap?,
        title: String,
        close: String,
    ) {
        // 底色
        canvas.drawColor(if (night) 0xFF16181A.toInt() else 0xFFF6F7F8.toInt())

        // 网格（裁剪到标题栏以下，滚动时不会盖住标题）
        canvas.save()
        canvas.clipRect(0f, g.headerH, g.width, g.height)
        val first = maxOf(0, g.firstVisibleIndex(scrollY, pageCount))
        val last = g.lastVisibleIndex(scrollY, pageCount)
        var i = first
        while (i <= last && i < pageCount) {
            drawCell(canvas, g, i, scrollY, i == currentPage, night, density, thumb)
            i++
        }
        canvas.restore()

        drawHeader(canvas, g, night, density, title, close)
    }

    private fun drawHeader(
        canvas: Canvas,
        g: PdfOverviewGeometry,
        night: Boolean,
        density: Float,
        title: String,
        close: String,
    ) {
        text.textSize = density * 17f
        text.color = if (night) 0xFFECECEC.toInt() else 0xFF1B1B1B.toInt()
        text.textAlign = Paint.Align.LEFT
        val baseline = g.headerH / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(title, g.padH, baseline, text)

        text.textSize = density * 14f
        text.color = if (night) 0xFF9AA0A6.toInt() else 0xFF6B6B6B.toInt()
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText(close, g.width - g.padH, baseline, text)
        text.textAlign = Paint.Align.LEFT

        // 标题栏下沿的一条 hairline
        fill.color = if (night) 0x1FFFFFFF else 0x14000000
        canvas.drawRect(0f, g.headerH - maxOf(1f, density * 0.5f), g.width, g.headerH, fill)
    }

    private fun drawCell(
        canvas: Canvas,
        g: PdfOverviewGeometry,
        index: Int,
        scrollY: Float,
        current: Boolean,
        night: Boolean,
        density: Float,
        thumb: (Int) -> Bitmap?,
    ) {
        val left = g.cellLeft(index)
        val top = g.cellTop(index) - scrollY + g.headerH
        val right = left + g.cellW
        val bottom = top + g.cellH
        val radius = density * 4f

        // 纸张
        rect.set(left, top, right, bottom)
        fill.color = if (night) 0xFF22262A.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(rect, radius, radius, fill)

        val bmp = thumb(index)
        if (bmp != null && !bmp.isRecycled) {
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawBitmap(bmp, null, rect, null)
            canvas.restore()
            // 夜间缩略图已经是反色后的，不再叠蒙层
        } else {
            // 占位：比白纸明显深一点的灰，中间三个小点，一眼看出这张还在生成
            fill.color = if (night) 0xFF2A3038.toInt() else 0xFFE6EAF1.toInt()
            canvas.drawRoundRect(rect, radius, radius, fill)
            fill.color = if (night) 0x33FFFFFF else 0x22000000
            val dotR = maxOf(1.2f, density * 1.4f)
            val dotGap = density * 7f
            val cy = top + g.cellH / 2f
            val cx = left + g.cellW / 2f
            canvas.drawCircle(cx - dotGap, cy, dotR, fill)
            canvas.drawCircle(cx, cy, dotR, fill)
            canvas.drawCircle(cx + dotGap, cy, dotR, fill)
        }

        // 细边
        stroke.strokeWidth = maxOf(1f, density * 0.7f)
        stroke.color = if (night) 0x22FFFFFF else 0x1A000000
        canvas.drawRoundRect(rect, radius, radius, stroke)

        // 当前页：外面再描一圈强调色
        if (current) {
            stroke.strokeWidth = maxOf(2f, density * 1.8f)
            stroke.color = ACCENT
            val out = density * 2.5f
            ring.set(left - out, top - out, right + out, bottom + out)
            canvas.drawRoundRect(ring, radius + out, radius + out, stroke)
        }

        // 页码
        text.textSize = density * 11f
        text.textAlign = Paint.Align.CENTER
        text.color = if (current) ACCENT else if (night) 0xFF8E9296.toInt() else 0xFF9A9A9A.toInt()
        val labelCy = bottom + g.labelH / 2f
        val labelBaseline = labelCy - (text.descent() + text.ascent()) / 2f
        canvas.drawText((index + 1).toString(), left + g.cellW / 2f, labelBaseline, text)
        text.textAlign = Paint.Align.LEFT
    }

    companion object {
        /** 强调色（当前页描边与页码）。 */
        private const val ACCENT = 0xFF4A9BF5.toInt()
    }
}

/**
 * 页面总览的缩略图缓存（移植自轻阅 ThumbCache）。
 * 注意：不调 Bitmap.recycle() —— 这些位图可能还被上一帧的显示列表引用着，丢掉引用交给 GC 即可。
 */
class PdfThumbCache {
    private val ready = SparseArray<Bitmap>()
    private val loading = SparseArray<Boolean>()

    fun get(index: Int): Bitmap? = ready.get(index)

    fun isLoading(index: Int): Boolean = loading.get(index) != null

    /** 还没图、也没在排队时才需要发起请求。 */
    fun needsRequest(index: Int): Boolean = ready.get(index) == null && loading.get(index) == null

    fun markLoading(index: Int) {
        loading.put(index, true)
    }

    fun clearLoading(index: Int) {
        loading.remove(index)
    }

    fun put(index: Int, bmp: Bitmap?) {
        if (bmp == null) return
        ready.put(index, bmp)
    }

    fun clear() {
        ready.clear()
        loading.clear()
    }

    /**
     * 只保留 [from, to] 以内的缩略图；数量超过 limit 时淘汰离窗口中心最远的，
     * 不能按 key 大小淘汰（否则会反复删掉最上面一排）。
     */
    fun evict(from: Int, to: Int, limit: Int) {
        for (k in ready.size() - 1 downTo 0) {
            val idx = ready.keyAt(k)
            if (idx < from || idx > to) ready.removeAt(k)
        }
        val center = (from + to) / 2
        while (ready.size() > limit) {
            var victim = -1
            var worst = -1
            for (k in 0 until ready.size()) {
                val idx = ready.keyAt(k)
                val dist = kotlin.math.abs(idx - center)
                if (dist > worst) {
                    worst = dist
                    victim = idx
                }
            }
            if (victim < 0) break
            ready.remove(victim)
        }
    }

    companion object {
        fun limitFor(firstVisible: Int, lastVisible: Int, columns: Int): Int {
            val visible = maxOf(0, lastVisible - firstVisible + 1)
            return minOf(48, maxOf(24, visible + 2 * columns * 2))
        }
    }
}
