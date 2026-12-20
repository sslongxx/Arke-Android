package com.arke.android.ui.preview.pdf

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Scroller

/**
 * 「连续缩放 + 惯性滚动」基类（移植自轻阅 ZoomScrollView）。
 *
 * 集中了 PDF 阅读器上已验证过的手势逻辑：
 * - 双指捏合缩放（16% ~ 400%），松手保持，不做档位吸附；
 * - 惯性滚动（注意 onFling 的手指速度与 Scroller 位移速度符号相反）；
 * - 双击放大 / 复位，锁定倍率时手势不改缩放；
 * - 右侧快速滚动条（轨道、滑块、拖动气泡），并显示页码/百分比；
 * - 单击内容区回调（用来切换工具栏）。
 *
 * 子类只需给出 zoom=1 时的内容尺寸，并用 zoom=1 坐标实现 [onDrawContent]。
 */
/**
 * 轻阅阅读器派生界面的默认配色：对齐原版 Arke 的 ground / 纸面语义色。
 * 真正显示时由 Compose 侧通过 [PdfZoomScrollView.setBackdropColor] 等接口注入当前主题色；
 * 这里的常量只作为原生 View 单独绘制时的兜底。
 */
internal object ArkePdfPalette {
    const val GROUND_LIGHT = 0xFFF3F3F3.toInt()
    const val GROUND_DARK = 0xFF101012.toInt()
    const val PAPER_LIGHT = 0xFFFFFFFF.toInt()
    const val PAPER_DARK = 0xFF222326.toInt()
    const val INK_LIGHT = 0xFF1B1B1B.toInt()
    const val INK_DARK = 0xFFCDD0D5.toInt()
    const val MUTED_LIGHT = 0xFF6B6B6B.toInt()
    const val MUTED_DARK = 0xFF8A8D92.toInt()
    const val LINE_LIGHT = 0x1A000000
    const val LINE_DARK = 0x14FFFFFF
    const val ACCENT_DEFAULT = 0xFFC2410C.toInt()

    fun ground(night: Boolean): Int = if (night) GROUND_DARK else GROUND_LIGHT
    fun paper(night: Boolean): Int = if (night) PAPER_DARK else PAPER_LIGHT
    fun ink(night: Boolean): Int = if (night) INK_DARK else INK_LIGHT
    fun muted(night: Boolean): Int = if (night) MUTED_DARK else MUTED_LIGHT
    fun line(night: Boolean): Int = if (night) LINE_DARK else LINE_LIGHT
}

abstract class PdfZoomScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    fun interface ZoomListener {
        fun onZoomSettled(zoom: Float)
    }

    interface Listener {
        /** 0..1，用于显示阅读进度。 */
        fun onScrollProgress(fraction: Float)
        fun onTap()
    }

    protected var zoom = 1f
    protected var scrollX = 0f
    protected var scrollY = 0f
    protected var viewW = 0
    protected var viewH = 0
    protected var night = false

    // ---- 快速滚动条 ----
    private var fastBarEnabled = true
    private var fastBarDragging = false
    private var fastBarAlpha = FAST_IDLE_ALPHA
    private var fastBarInset = 0
    private val fastBarPainter = FastScrollPainter()

    private val scroller = Scroller(context)
    private val gestures by lazy { GestureDetector(context, GestureListener()) }
    private val scaleDetector by lazy { ScaleGestureDetector(context, ScaleListener()) }
    private var listener: Listener? = null
    private var zoomListener: ZoomListener? = null
    private var zoomLocked = false

    init {
        isFocusable = true
    }

    // ------------------------------------------------------------ 子类接口

    /** zoom=1 时的内容高度（px）。 */
    protected abstract fun contentHeightZ1(): Float

    /** zoom=1 时的内容宽度（px），默认等于视图宽度。 */
    protected open fun contentWidthZ1(): Float = viewW.toFloat()

    protected open fun contentReady(): Boolean = true

    /** 用 zoom=1 坐标绘制内容；画布已被平移与缩放。 */
    protected abstract fun onDrawContent(canvas: Canvas)

    protected open fun onScaleChanged() {}

    /** 滚动位置变化（手指拖动、惯性、跳页、缩放都会触发）。 */
    protected open fun onScrollChanged() {}

    /** 缩放稳定下来（捏合松手、双击缩放结束）后回调。 */
    protected open fun onZoomSettled() {}

    protected open fun onNightChanged() {}

    /** 内容坐标（zoom=1 单位）上的单击；返回 true 表示已消费。 */
    protected open fun onContentTap(contentX: Float, contentY: Float): Boolean = false

    protected open fun onContentLongPress(contentX: Float, contentY: Float) {}

    private var backdropColor: Int? = null

    /** 由 Compose 侧传入当前主题的纸面底色（Arke ground / 夜间 PDF 底色）。 */
    fun setBackdropColor(color: Int) {
        if (backdropColor == color) return
        backdropColor = color
        invalidate()
    }

    protected open fun backgroundColor(): Int = backdropColor ?: ArkePdfPalette.ground(night)

    // ------------------------------------------------------------ 对外 API

    fun setListener(l: Listener?) {
        listener = l
    }

    fun setZoomListener(l: ZoomListener?) {
        zoomListener = l
    }

    fun setZoomLocked(locked: Boolean) {
        zoomLocked = locked
    }

    fun isZoomLocked(): Boolean = zoomLocked

    /** 直接设定倍率（保持视口中心不动），参数是显示倍率。 */
    fun setZoomLevel(z: Float) {
        setZoom(zoomToInternal(z), viewW / 2f, viewH / 2f)
    }

    open fun setNightEnabled(n: Boolean) {
        if (night == n) return
        night = n
        onNightChanged()
        invalidate()
    }

    fun isNight(): Boolean = night

    fun currentZoom(): Float = displayZoom()

    /** 对外显示的倍率（相对适应宽度）。 */
    protected open fun displayZoom(): Float = zoom * zoomDisplayFactor()

    protected open fun zoomDisplayFactor(): Float = 1f

    protected open fun zoomToInternal(display: Float): Float {
        val f = zoomDisplayFactor()
        return if (f > 0.01f) display / f else display
    }

    protected fun notifyZoomSettled() {
        onZoomSettled()
        zoomListener?.onZoomSettled(displayZoom())
    }

    fun totalContentHeight(): Float = contentHeightZ1() * zoom

    fun scrollToY(y: Float) {
        scrollY = clamp(y, 0f, maxScrollY())
        onScrollChanged()
        notifyProgress()
        invalidate()
    }

    // ------------------------------------------------------------ 几何

    protected fun maxScrollY(): Float = maxOf(0f, contentHeightZ1() * zoom - viewH)

    protected fun maxScrollX(): Float = maxOf(0f, contentWidthZ1() * zoom - viewW)

    private fun clampScroll() {
        scrollY = clamp(scrollY, 0f, maxScrollY())
        scrollX = clamp(scrollX, 0f, maxScrollX())
    }

    private fun notifyProgress() {
        showFastBar()
        val max = maxScrollY()
        listener?.onScrollProgress(if (max <= 0f) 1f else clamp(scrollY / max, 0f, 1f))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        viewW = w
        viewH = h
        clampScroll()
        invalidate()
    }

    /** 直接设定缩放，保持 (focusX, focusY) 处内容不动。 */
    protected fun setZoom(newZoom: Float, focusX: Float, focusY: Float) {
        val oldZoom = zoom
        val target = clamp(newZoom, MIN_ZOOM, MAX_ZOOM)
        if (target == oldZoom) return
        val cY = (scrollY + focusY) / oldZoom
        val cX = (scrollX + focusX) / oldZoom
        zoom = target
        scrollY = cY * zoom - focusY
        scrollX = cX * zoom - focusX
        clampScroll()
        onScaleChanged()
        onScrollChanged()
        notifyZoomSettled()
        notifyProgress()
        invalidate()
    }

    // ------------------------------------------------------------ 快速滚动条

    fun setFastBarEnabled(on: Boolean) {
        if (fastBarEnabled == on) return
        fastBarEnabled = on
        invalidateFastBar()
    }

    fun setFastBarInset(px: Int) {
        fastBarInset = maxOf(0, px)
        invalidateFastBar()
    }

    fun isFastBarEnabled(): Boolean = fastBarEnabled

    /** 拖动气泡里的文字，默认 null = 百分比；PDF 子类覆写为「12 / 373」。 */
    protected open fun fastBarLabel(progress: Float): String? = null

    private fun dp(v: Float): Float = v * density()

    private fun density(): Float = resources.displayMetrics.density

    private fun fastBarVisible(): Boolean =
        fastBarEnabled && viewW > 0 && viewH > 0 && maxScrollY() > 0.5f

    private fun fastBarTrackTop(): Float = maxOf(dp(8f), fastBarInset + dp(6f))

    private fun fastBarTrackH(): Float =
        maxOf(0f, viewH - fastBarTrackTop() - dp(8f))

    private fun fastBarThumbH(): Float = FastScrollGeometry.thumbHeight(
        viewH.toFloat(), contentHeightZ1() * zoom, fastBarTrackH(), dp(FAST_MIN_THUMB_DP),
    )

    private fun fastBarProgress(): Float {
        val max = maxScrollY()
        return if (max <= 0f) 0f else FastScrollGeometry.clamp01(scrollY / max)
    }

    private fun invalidateFastBar() {
        if (viewW <= 0) {
            invalidate()
            return
        }
        invalidate()
    }

    private fun showFastBar() {
        if (!fastBarVisible()) return
        if (fastBarDragging) {
            fastBarAlpha = 1f
            invalidateFastBar()
            return
        }
        removeCallbacks(fastBarFade)
        if (fastBarAlpha < 1f) {
            fastBarAlpha = 1f
            invalidateFastBar()
        }
        postDelayed(fastBarFade, FAST_FADE_DELAY_MS)
    }

    private val fastBarFade: Runnable = object : Runnable {
        override fun run() {
            if (fastBarDragging) return
            if (fastBarAlpha <= FAST_IDLE_ALPHA + 0.01f) return
            fastBarAlpha = maxOf(FAST_IDLE_ALPHA, fastBarAlpha - 0.15f)
            invalidateFastBar()
            if (fastBarAlpha > FAST_IDLE_ALPHA + 0.01f) postDelayed(this, 45L)
        }
    }

    private fun drawFastBar(canvas: Canvas) {
        if (!fastBarVisible()) return
        val trackTop = fastBarTrackTop()
        val trackH = fastBarTrackH()
        val thumbH = fastBarThumbH()
        val progress = fastBarProgress()
        val thumbTop = FastScrollGeometry.thumbTop(progress, trackTop, trackH, thumbH)
        val label = if (fastBarDragging) {
            FastScrollPainter.labelFor(fastBarLabel(progress), progress)
        } else {
            null
        }
        fastBarPainter.draw(
            canvas, viewW.toFloat(), viewH.toFloat(), trackTop, trackH, thumbTop, thumbH,
            density(), fastBarDragging, night, fastBarAlpha, label,
        )
    }

    private fun dragFastBar(y: Float) {
        val thumbH = fastBarThumbH()
        val p = FastScrollGeometry.progressAt(y, fastBarTrackTop(), fastBarTrackH(), thumbH)
        scrollToY(maxScrollY() * p)
        invalidateFastBar()
    }

    // ------------------------------------------------------------ 绘制

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backgroundColor())
        if (viewW <= 0 || viewH <= 0) return
        if (!contentReady()) {
            onDrawContent(canvas)
            return
        }
        val z = zoom
        val contentW = contentWidthZ1() * z
        val originX = if (contentW <= viewW) (viewW - contentW) / 2f else -scrollX
        canvas.save()
        canvas.translate(originX, -scrollY)
        canvas.scale(z, z)
        onDrawContent(canvas)
        canvas.restore()
        drawFastBar(canvas)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = clamp(scroller.currX.toFloat(), 0f, maxScrollX())
            scrollY = clamp(scroller.currY.toFloat(), 0f, maxScrollY())
            onScrollChanged()
            notifyProgress()
            invalidate()
        }
    }

    private fun scrollByInternal(dx: Float, dy: Float) {
        scrollX = clamp(scrollX + dx, 0f, maxScrollX())
        scrollY = clamp(scrollY + dy, 0f, maxScrollY())
        onScrollChanged()
        notifyProgress()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 右侧滚动条优先：从边缘按下即进入拖动，不再交给缩放手势
        if (fastBarVisible()) {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN &&
                event.x >= viewW - dp(FAST_TOUCH_DP)
            ) {
                fastBarDragging = true
                scroller.forceFinished(true)
                removeCallbacks(fastBarFade)
                dragFastBar(event.y)
                return true
            }
            if (fastBarDragging) {
                if (action == MotionEvent.ACTION_MOVE) {
                    dragFastBar(event.y)
                    return true
                }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    fastBarDragging = false
                    showFastBar()
                    invalidateFastBar()
                    return true
                }
                return true
            }
        }
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(fastBarFade)
        super.onDetachedFromWindow()
    }

    private inner class GestureListener : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            scrollByInternal(dx, dy)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            // GestureDetector 给的是手指速度（上滑为负），Scroller 用滚动位移速度，符号相反
            scroller.fling(
                scrollX.toInt(), scrollY.toInt(), (-vx).toInt(), (-vy).toInt(),
                0, maxScrollX().toInt(), 0, maxScrollY().toInt(),
            )
            invalidate()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (zoomLocked) return true
            setZoom(if (zoom > 1.2f) 1f else DOUBLE_TAP_ZOOM, e.x, e.y)
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val cx = (scrollX + e.x) / zoom
            val cy = (scrollY + e.y) / zoom
            if (onContentTap(cx, cy)) return true
            listener?.onTap()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val cx = (scrollX + e.x) / zoom
            val cy = (scrollY + e.y) / zoom
            onContentLongPress(cx, cy)
        }
    }

    private inner class ScaleListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean = true

        override fun onScale(d: ScaleGestureDetector): Boolean {
            if (zoomLocked) return true
            val oldZoom = zoom
            val newZoom = clamp(oldZoom * d.scaleFactor, MIN_ZOOM, MAX_ZOOM)
            if (newZoom != oldZoom) {
                val focusX = d.focusX
                val focusY = d.focusY
                val cY = (scrollY + focusY) / oldZoom
                val cX = (scrollX + focusX) / oldZoom
                zoom = newZoom
                scrollY = cY * zoom - focusY
                scrollX = cX * zoom - focusX
                clampScroll()
                onScaleChanged()
                notifyProgress()
                invalidate()
            }
            return true
        }

        override fun onScaleEnd(d: ScaleGestureDetector) {
            // 不做档位吸附：松手后保持当前缩放
            onScaleChanged()
            notifyZoomSettled()
            notifyProgress()
            invalidate()
        }
    }

    companion object {
        const val MIN_ZOOM = 0.16f
        const val MAX_ZOOM = 4f
        const val DOUBLE_TAP_ZOOM = 2.5f

        private const val FAST_IDLE_ALPHA = 0.55f
        private const val FAST_FADE_DELAY_MS = 900L
        private const val FAST_TOUCH_DP = 30f
        private const val FAST_MIN_THUMB_DP = 44f

        fun clamp(v: Float, lo: Float, hi: Float): Float =
            if (v < lo) lo else if (v > hi) hi else v
    }
}
