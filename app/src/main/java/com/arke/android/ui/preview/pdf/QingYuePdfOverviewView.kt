package com.arke.android.ui.preview.pdf

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.Scroller

/**
 * 「页面总览」：一屏缩略图网格，点一下就跳过去（移植自轻阅 PageOverviewView，MIT 协议）。
 *
 * 手势/惯性在 Gestures 里，缩略图从 [QingYuePdfView] 那边排队生成（复用同一个单线程与 PdfRenderer 锁），
 * 关掉面板后回来的响应会被「代号」作废，避免白干活。
 */
class QingYuePdfOverviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        /** 用户点了第 page0 页。 */
        fun onPickPage(page0: Int)

        /** 用户点了「关闭」或空白处要求退出。 */
        fun onCloseRequested()
    }

    private var source: QingYuePdfView? = null
    private var listener: Listener? = null
    private var night = false
    private var accent = ArkePdfPalette.ACCENT_DEFAULT
    private var opened = false

    private var generation = 0
    private var pageCount = 0
    private var currentPage = 0
    private var aspect = 841f / 595f
    private var scrollY = 0f

    /** 刚打开时要把当前页滚到中间；等真正量出尺寸后（onDraw）再做。 */
    private var pendingScrollToCurrent = false
    private var topInset = 0

    private val scroller = Scroller(context)
    private val gestures by lazy { GestureDetector(context, Gestures()) }
    private val painter = PdfOverviewPainter()
    private val thumbs = PdfThumbCache()
    private var geometry: PdfOverviewGeometry? = null

    init {
        isFocusable = true
        isClickable = true
    }

    // ------------------------------------------------------------ 对外 API

    fun setListener(l: Listener?) {
        listener = l
    }

    /** 由 Compose 侧传入当前主题强调色（当前页描边与页码）。 */
    fun setAccent(color: Int) {
        if (accent == color) return
        accent = color
        invalidate()
    }

    fun isOpen(): Boolean = opened

    /** 打开面板：读一遍文档状态，滚到当前页附近。 */
    fun openPanel(pv: QingYuePdfView?, nightMode: Boolean) {
        source = pv
        opened = true
        generation++
        recycleThumbs()
        geometry = null
        night = nightMode
        pageCount = pv?.pageCount() ?: 0
        aspect = pv?.pageAspect() ?: 1.414f
        currentPage = pv?.currentPage() ?: 0
        scrollY = 0f
        pendingScrollToCurrent = true
        visibility = VISIBLE
        invalidate()
    }

    fun closePanel() {
        opened = false
        generation++
        // 队列里还没跑的缩略图任务立刻作废，否则「点缩略图跳页」要等它们跑完
        source?.cancelThumbnails()
        recycleThumbs()
        visibility = GONE
    }

    /** 夜间切换后重来一遍缩略图（反色规则变了）。 */
    fun setNightMode(n: Boolean) {
        if (night == n) return
        night = n
        generation++
        recycleThumbs()
        invalidate()
    }

    /** 状态栏高度：总览整屏铺满，标题栏和关闭按钮要往下让这么多。 */
    fun setTopInset(px: Int) {
        if (px == topInset) return
        topInset = px
        geometry = null
        invalidate()
    }

    // ------------------------------------------------------------ 几何

    private fun density(): Float = resources.displayMetrics.density

    private fun geometry(): PdfOverviewGeometry? {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return null
        val current = geometry
        if (current == null || current.width != w.toFloat() || current.height != h.toFloat()) {
            val d = density()
            val created = PdfOverviewGeometry(
                width = w.toFloat(),
                height = h.toFloat(),
                headerH = 56 * d + topInset,
                padH = 16 * d,
                padTop = 12 * d,
                padBottom = 24 * d,
                gapX = 12 * d,
                gapY = 16 * d,
                labelH = 22 * d,
                aspect = aspect,
                minCellPx = 100 * d,
            )
            geometry = created
            return created
        }
        return current
    }

    // ------------------------------------------------------------ 绘制

    override fun onDraw(canvas: Canvas) {
        val g = geometry() ?: return
        // 打开瞬间还没有尺寸，等这一帧量出来了再定位到当前页
        if (pendingScrollToCurrent) {
            pendingScrollToCurrent = false
            scrollY = g.scrollForIndex(currentPage, pageCount)
        }
        requestThumbs(g)
        painter.draw(
            canvas = canvas,
            g = g,
            scrollY = scrollY,
            pageCount = pageCount,
            currentPage = currentPage,
            night = night,
            density = density(),
            thumb = { index -> thumbs.get(index) },
            title = "页面总览",
            close = "关闭",
            accent = accent,
        )
    }

    // ------------------------------------------------------------ 缩略图

    private fun requestThumbs(g: PdfOverviewGeometry) {
        if (source == null || pageCount <= 0) return
        val first = g.firstVisibleIndex(scrollY, pageCount)
        val last = g.lastVisibleIndex(scrollY, pageCount)
        if (first < 0 || last < first) return

        val from = maxOf(0, first - g.columns)
        val to = minOf(pageCount - 1, last + g.columns)
        val w = maxOf(32, g.cellW.toInt())
        // 告诉正文只关心这一片：滑走之后队列里的旧任务会自动跳过
        source?.setThumbWindow(from, to)

        // 渲染顺序：① 当前页（但在附近时才先排）② 屏幕可见行 ③ 上下各一圈预备
        if (currentPage in from..to) requestThumb(currentPage, w)
        for (i in first..last) requestThumb(i, w)
        for (i in from until first) requestThumb(i, w)
        for (i in last + 1..to) requestThumb(i, w)

        val keepFrom = maxOf(0, first - 2 * g.columns)
        val keepTo = minOf(pageCount - 1, last + 2 * g.columns)
        thumbs.evict(keepFrom, keepTo, PdfThumbCache.limitFor(first, last, g.columns))
    }

    private fun requestThumb(index: Int, targetW: Int) {
        val src = source ?: return
        if (!thumbs.needsRequest(index)) return
        thumbs.markLoading(index)
        val gen = generation
        src.requestThumbnail(index, targetW) { idx, bmp ->
            thumbs.clearLoading(idx)
            if (gen != generation) {
                // 面板已关或已换文档：结果还没交给视图显示，直接回收，别等 GC
                bmp?.let { runCatching { it.recycle() } }
                return@requestThumbnail
            }
            if (bmp == null) return@requestThumbnail // 坏页：保持占位，不反复重试
            thumbs.put(idx, bmp)
            invalidate()
        }
    }

    private fun recycleThumbs() {
        thumbs.clear()
    }

    // ------------------------------------------------------------ 手势

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestures.onTouchEvent(event)
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val g = geometry()
            if (g != null) scrollY = g.clampScroll(scroller.currY.toFloat(), pageCount)
            invalidate()
        }
    }

    private inner class Gestures : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            val g = geometry() ?: return true
            scrollY = g.clampScroll(scrollY + dy, pageCount)
            invalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            val g = geometry()
            if (g == null || pageCount <= 0) return true
            // onFling 的 vy 与 Scroller 的符号约定相反
            scroller.fling(
                0, scrollY.toInt(), 0, (-vy).toInt(),
                0, 0, 0, g.maxScroll(pageCount).toInt(),
            )
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val g = geometry() ?: return true
            val x = e.x
            val y = e.y
            if (y < g.headerH && x > width - density() * 88f) {
                listener?.onCloseRequested()
                return true
            }
            val index = g.indexAt(x, y, scrollY, pageCount)
            if (index >= 0) listener?.onPickPage(index)
            return true
        }
    }
}
