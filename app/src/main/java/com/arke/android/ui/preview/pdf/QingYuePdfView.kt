package com.arke.android.ui.preview.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.AttributeSet
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 轻阅版 PDF 阅读视图（移植自 github.com/sslongxx/qingyue 的 PdfPageView，MIT 协议）。
 *
 * 只负责 PDF 特有的三件事：
 * 1. 用系统 [PdfRenderer] 逐页渲染成位图，并做缓存与淘汰；
 * 2. 页面排版（各页在 zoom=1 坐标系里的位置与高度）；
 * 3. 把自己画出来 —— 连续滚动、缩放、惯性的手势与滚动状态都在 [PdfZoomScrollView] 里。
 *
 * 线程模型：渲染只在单线程 worker 上做（PdfRenderer 非线程安全），结果 post 回主线程；
 * 回调时会校验「请求时的缩放刻度与夜间模式」是否仍然有效，避免把过期的位图当成当前的。
 */
class QingYuePdfView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : PdfZoomScrollView(context, attrs) {

    interface PdfListener {
        fun onReady(count: Int)
        fun onPageChanged(page0: Int, count: Int)
        fun onError(message: String)
    }

    /** 缩略图回调（主线程）。bmp 为 null 表示这一页取不出来。 */
    fun interface ThumbListener {
        fun onThumbnail(index: Int, bmp: Bitmap?)
    }

    // ---------- 文档 ----------
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val lock = Any()
    private var pageCount = 0
    private var aspect: FloatArray? = null // 每页 高/宽
    private var pageBroken: BooleanArray? = null
    private var pageMissing: BooleanArray? = null
    private var ready = false
    private var errorMessage: String? = null
    private var pdfListener: PdfListener? = null

    @Volatile
    private var closed = false

    /** 总览面板打开时暂停正文渲染（省得为看不见的页排队）。 */
    @Volatile
    private var paused = false

    // ---- 缩略图任务的作废机制 ----
    @Volatile
    private var thumbGen = 0
    @Volatile
    private var thumbFrom = -1
    @Volatile
    private var thumbTo = -1

    /** 页尺寸后台探测的代次：换文档 / 关闭时 +1，旧探测线程看到就退出。 */
    @Volatile
    private var probeGen = 0

    // ---------- 排版（zoom=1 坐标） ----------
    private var pad = 0
    private var gap = 0
    private var topPad = 0
    private var botPad = 0
    private var baseTopPad = 0
    private var topInset = 0
    private var baseWidth = 0f
    private var pageTopZ1: FloatArray? = null
    private var contentZ1 = 0f

    // ---------- 位图缓存 ----------
    private var bitmaps: Array<Bitmap?>? = null
    private var bitmapStep: IntArray? = null
    private var rendering: BooleanArray? = null
    private var cacheBytes = 0L
    private var cacheBudget = CACHE_BUDGET_BYTES

    /**
     * 保护「正在被缩略图线程缩放」的缓存位图：正文渲染、裁剪、关闭都在主线程，
     * 只有 [requestThumbnail] 会在 worker 线程读缓存里的位图。显式 recycle 必须和它互斥。
     */
    private val bitmapLock = Any()

    @Volatile
    private var renderStep = 4 // 4 == 1.0f（worker 线程要读）

    // ---------- 模式 ----------
    @Volatile
    private var nightMode = NIGHT_OFF
    private var currentPage = -1

    // 当前视口覆盖的页范围（UI 线程写、worker 线程读）
    @Volatile
    private var wantFrom = -1
    @Volatile
    private var wantTo = -1

    private val pagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pageBgPaint = Paint()
    private val borderPaint = Paint()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint()
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val cardClip = Path()

    private val ui = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    init {
        val d = resources.displayMetrics.density
        pad = (8 * d).toInt()
        gap = (10 * d).toInt()
        topPad = (10 * d).toInt()
        baseTopPad = topPad
        botPad = (16 * d).toInt()

        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = max(1f, d * 0.5f)
        borderPaint.color = 0x33000000
        textPaint.textSize = 14 * d
        textPaint.textAlign = Paint.Align.CENTER
        pageBgPaint.color = 0xFFFFFFFF.toInt()
        dimPaint.color = 0x66000000
    }

    // ------------------------------------------------------------ 对外 API

    fun setPdfListener(l: PdfListener?) {
        pdfListener = l
    }

    fun pageCount(): Int = pageCount

    fun currentPage(): Int = max(0, currentPage)

    fun isReady(): Boolean = ready

    fun nightModeValue(): Int = nightMode

    /**
     * 整本统一用的页面「高/宽」。
     * 页面总览的网格要求所有格子一样大才整齐，所以用首页的比例。
     */
    fun pageAspect(): Float {
        val values = aspect
        if (values == null || values.isEmpty()) return 841f / 595f
        val a = values[0]
        return if (a > 0.05f) a else 841f / 595f
    }

    /** 作废队列里所有还没开跑的缩略图任务。 */
    fun cancelThumbnails() {
        thumbGen++
        thumbFrom = -1
        thumbTo = -1
    }

    /** 告诉正文：现在只关心这几页的缩略图，超出范围的任务排到就跳过。 */
    fun setThumbWindow(from: Int, to: Int) {
        thumbFrom = from
        thumbTo = to
    }

    /**
     * 生成第 index 页的缩略图（宽 targetW）。
     * 走和正文渲染同一条单线程 + 同一把锁（PdfRenderer 不是线程安全的）；
     * 已经渲染过的页直接从现有位图缩一张。
     */
    fun requestThumbnail(index: Int, targetW: Int, cb: ThumbListener) {
        if (!ready || index < 0 || index >= pageCount || targetW < 16 || closed) {
            cb.onThumbnail(index, null)
            return
        }
        val genAtRequest = thumbGen
        runCatching {
            worker.execute {
                if (genAtRequest != thumbGen || !thumbStillWanted(index)) {
                    // 面板已关 / 已经滑走了：立刻放弃，把队列让给正文渲染
                    ui.post { cb.onThumbnail(index, null) }
                    return@execute
                }
                var out: Bitmap? = null
                try {
                    val scaled = synchronized(bitmapLock) {
                        val cached = bitmaps?.getOrNull(index)
                        if (cached != null && !cached.isRecycled) {
                            val w = min(targetW, cached.width)
                            val h = max(1, Math.round(w.toFloat() * cached.height / cached.width))
                            Bitmap.createScaledBitmap(cached, w, h, true)
                        } else {
                            null
                        }
                    }
                    if (scaled != null) {
                        out = scaled
                    } else {
                        synchronized(lock) {
                            val rd = renderer
                            if (rd != null && !closed) {
                                val p = rd.openPage(index)
                                try {
                                    val pw = max(1, p.width)
                                    val ph = max(1, p.height)
                                    val h = max(1, Math.round(targetW.toFloat() * ph / pw))
                                    val bmp = Bitmap.createBitmap(targetW, h, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(Color.WHITE)
                                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    if (nightMode == NIGHT_INVERT) {
                                        NightFilter.smartInvert(bmp)
                                    } else if (nightMode == NIGHT_DIM) {
                                        val dimCanvas = Canvas(bmp)
                                        val paint = Paint().apply { color = 0x66000000 }
                                        dimCanvas.drawRect(
                                            0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), paint,
                                        )
                                    }
                                    out = bmp
                                } finally {
                                    closePage(p)
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    out?.let { runCatching { it.recycle() } }
                    out = null
                }
                val result = out
                ui.post { cb.onThumbnail(index, result) }
            }
        }.onFailure { cb.onThumbnail(index, null) }
    }

    private fun thumbStillWanted(index: Int): Boolean {
        val from = thumbFrom
        val to = thumbTo
        if (from < 0 || to < from) return true
        return index in from..to
    }

    fun setPaused(p: Boolean) {
        paused = p
        if (!p) invalidate()
    }

    /**
     * 夜间模式：日间 / 智能反色 / 暗色。
     * 反色在渲染时按像素色度处理（见 [NightFilter]），所以切换模式必须丢弃旧位图。
     */
    fun setNightMode(mode: Int) {
        if (nightMode == mode) return
        nightMode = mode
        night = mode != NIGHT_OFF
        pageBgPaint.color = if (night) 0xFF303030.toInt() else 0xFFFFFFFF.toInt()
        releaseAllBitmaps()
        invalidate()
    }

    override fun setNightEnabled(n: Boolean) {
        setNightMode(if (n) NIGHT_INVERT else NIGHT_OFF)
    }

    /** 顶栏高度：让首页顶部不被悬浮胶囊遮住。 */
    fun setTopInset(px: Int) {
        if (px == topInset) return
        topInset = px
        topPad = baseTopPad + topInset
        computeLayout()
        scrollToY(scrollY)
    }

    /**
     * 位图内存预算：按系统给的单进程堆取三分之一，夹在 16–64 MB。
     * 每页 ARGB 位图约 19 MB（1888×2681），原先的 96 MB 预算会同时留住 5 页，
     * 滚动时还要叠加在渲染的临时位图，在 192 MB heap 的真机上峰值过高。
     */
    fun setMemoryClass(mb: Int) {
        cacheBudget = max(16L, min(64L, mb / 3L)) * 1024 * 1024
        trimCache(max(0, currentPage))
        invalidate()
    }

    fun openFile(file: File) {
        resetDocument()
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            postError(e.message?.takeIf { it.isNotEmpty() } ?: e.javaClass.simpleName)
            return
        }
        initRendererAsync()
    }

    /** 接管 pfd 的所有权（关闭本视图时会一并关闭）。 */
    fun openDescriptor(p: ParcelFileDescriptor) {
        resetDocument()
        pfd = p
        initRendererAsync()
    }

    fun close() {
        closed = true
        recycleBitmaps()
        synchronized(lock) {
            renderer?.let { runCatching { it.close() } }
            renderer = null
            pfd?.let { runCatching { it.close() } }
            pfd = null
        }
        ready = false
        runCatching { worker.shutdownNow() }
    }

    /** 跳到第 page0 页（0 起）。 */
    fun jumpToPage(page0: Int) {
        if (!ready) return
        val tops = pageTopZ1 ?: return
        val i = page0.coerceIn(0, pageCount - 1)
        scrollToY(clamp(tops[i] * zoom - topPad * zoom, 0f, maxScrollY()))
        scrollX = 0f
        updateCurrentPage()
    }

    // ------------------------------------------------------------ 基类钩子

    override fun contentHeightZ1(): Float = contentZ1

    override fun contentWidthZ1(): Float = baseWidth + 2 * pad

    override fun contentReady(): Boolean = ready

    override fun fastBarLabel(progress: Float): String? {
        if (!ready || pageTopZ1 == null || pageCount <= 0) return null
        return "${pageAt(viewH * 0.35f) + 1} / $pageCount"
    }

    override fun backgroundColor(): Int =
        if (night) 0xFF0F1216.toInt() else 0xFFF2F6FC.toInt()

    override fun onNightChanged() {
        releaseAllBitmaps()
    }

    override fun onScrollChanged() {
        updateCurrentPage()
    }

    override fun onZoomSettled() {
        updateRenderStep()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeLayout()
        if (ready && (oldw != w || oldh != h)) releaseAllBitmaps()
        scrollToY(scrollY)
        updateCurrentPage()
    }

    // ------------------------------------------------------------ 打开文档

    private fun resetDocument() {
        probeGen++
        recycleBitmaps()
        ready = false
        errorMessage = null
        pageCount = 0
        aspect = null
        pageBroken = null
        pageMissing = null
        pageTopZ1 = null
        bitmaps = null
        bitmapStep = null
        rendering = null
        cacheBytes = 0
        currentPage = -1
        wantFrom = -1
        wantTo = -1
        scrollX = 0f
        scrollY = 0f
        zoom = 1f
        renderStep = 4
        synchronized(lock) {
            renderer?.let { runCatching { it.close() } }
            renderer = null
            pfd?.let { runCatching { it.close() } }
            pfd = null
        }
    }

    private fun initRendererAsync() {
        invalidate()
        val fd = pfd ?: return
        if (closed) return
        val gen = probeGen
        // 复制一份独立的 fd：过期任务即使与 resetDocument 并发，也不会因为原 fd 被关而报错
        val dup = runCatching { ParcelFileDescriptor.dup(fd.fileDescriptor) }.getOrNull()
        if (dup == null) {
            if (gen == probeGen && !closed) postError("无法读取文件描述符")
            return
        }
        runCatching {
            worker.execute {
            var r: PdfRenderer? = null
            fun fail(message: String) {
                runCatching { r?.close() }
                runCatching { dup.close() }
                if (gen == probeGen && !closed) postError(message)
            }
            try {
                if (gen != probeGen || closed) {
                    runCatching { dup.close() }
                    return@execute
                }
                val rv = PdfRenderer(dup)
                r = rv
                val n = rv.pageCount
                if (n <= 0) {
                    fail("文件没有页面")
                    return@execute
                }

                // 启动时只探测前几页，拿一个可用的页宽高比当整本默认值
                var refAspect = 842f / 595f // A4 兜底
                val broken = BooleanArray(n)
                val missing = BooleanArray(n)
                var refPage = -1
                val probeFirst = min(n, 32)
                var i = 0
                while (i < probeFirst && refPage < 0) {
                    var p: PdfRenderer.Page? = null
                    try {
                        p = rv.openPage(i)
                        val w = p.width
                        val h = p.height
                        if (w > 0 && h > 0) {
                            refAspect = h.toFloat() / w.toFloat()
                            refPage = i
                        } else {
                            broken[i] = true
                            missing[i] = true
                        }
                    } catch (t: Throwable) {
                        broken[i] = true
                        missing[i] = true
                    } finally {
                        closePage(p)
                    }
                    i++
                }
                if (refPage < 0) {
                    fail("前几页都无法显示，文件可能已损坏")
                    return@execute
                }

                // 文档在打开期间被重新打开/关闭：丢弃本次结果，不覆盖新状态
                if (gen != probeGen || closed) {
                    runCatching { rv.close() }
                    return@execute
                }

                val asp = FloatArray(n) { refAspect }
                synchronized(lock) {
                    renderer = rv
                    pageCount = n
                    aspect = asp
                    pageBroken = broken
                    pageMissing = missing
                    bitmaps = arrayOfNulls(n)
                    bitmapStep = IntArray(n) { -1 }
                    rendering = BooleanArray(n)
                    ready = true
                }
                val gen = probeGen
                ui.post {
                    computeLayout()
                    updateCurrentPage()
                    pdfListener?.onReady(n)
                    invalidate()
                }
                // 其余页的真实尺寸在后台分块补齐（用户开始滚动就停，避免重排跳动）
                probePageSizes(rv, n, asp, broken, missing, gen)
            } catch (se: SecurityException) {
                fail("有密码保护，暂不支持预览")
            } catch (t: Throwable) {
                val detail = t.message?.takeIf { it.isNotEmpty() } ?: t.javaClass.simpleName
                fail(detail)
            }
            }
        }
    }

    /**
     * 后台分块探测每页真实宽高比（每 24 页提交一次）。
     * 只有在用户还没滚动（scrollY 约等于 0）时才允许重排；一旦滚动到别处，
     * 重排会让当前阅读位置突然跳走，宁可保留「整本按首页尺寸」的近似。
     */
    private fun probePageSizes(
        r: PdfRenderer,
        n: Int,
        asp: FloatArray,
        broken: BooleanArray,
        missing: BooleanArray,
        genStart: Int,
    ) {
        val thread = Thread({
            try {
                Thread.sleep(400) // 先把首页让给用户，别抢 CPU
            } catch (e: InterruptedException) {
                return@Thread
            }
            val chunk = 24
            var base = 0
            while (base < n) {
                if (genStart != probeGen || closed) return@Thread
                val from = base
                val to = min(n, base + chunk)
                val chunkAsp = FloatArray(to - from)
                val chunkBad = BooleanArray(to - from)
                for (i in from until to) {
                    // 总览打开时让路：缩略图也要用这把锁
                    if (genStart != probeGen || closed || paused) return@Thread
                    val page: PdfRenderer.Page? = try {
                        synchronized(lock) {
                            if (renderer === r) r.openPage(i) else null
                        }
                    } catch (t: Throwable) {
                        null
                    }
                    if (page != null) {
                        try {
                            val w = page.width
                            val h = page.height
                            if (w > 0 && h > 0) chunkAsp[i - from] = h.toFloat() / w.toFloat()
                            else chunkBad[i - from] = true
                        } catch (t: Throwable) {
                            chunkBad[i - from] = true
                        } finally {
                            closePage(page)
                        }
                    } else {
                        chunkBad[i - from] = true
                    }
                    try {
                        Thread.sleep(20)
                    } catch (e: InterruptedException) {
                        return@Thread
                    }
                }
                ui.post {
                    if (genStart != probeGen || closed || !ready) return@post
                    if (scrollY > 1f) {
                        probeGen++ // 用户已经在读别的位置，放弃重排
                        return@post
                    }
                    var relayout = false
                    synchronized(lock) {
                        for (k in chunkAsp.indices) {
                            val idx = from + k
                            if (idx >= pageCount) break
                            if (chunkBad[k]) {
                                pageBroken?.let { if (idx < it.size) it[idx] = true }
                                pageMissing?.let { if (idx < it.size) it[idx] = true }
                            } else if (chunkAsp[k] > 0) {
                                val current = aspect
                                if (current != null && idx < current.size &&
                                    abs(chunkAsp[k] - current[idx]) > 0.002f
                                ) {
                                    current[idx] = chunkAsp[k]
                                    relayout = true
                                }
                            }
                        }
                    }
                    if (relayout) {
                        computeLayout()
                        invalidate()
                    }
                }
                base += chunk
            }
        }, "pdf-page-probe")
        thread.priority = Thread.MIN_PRIORITY
        thread.isDaemon = true
        thread.start()
    }

    private fun closePage(p: PdfRenderer.Page?) {
        if (p != null) runCatching { p.close() }
    }

    private fun postError(msg: String) {
        ui.post {
            errorMessage = msg
            ready = false
            invalidate()
            pdfListener?.onError(msg)
        }
    }

    // ------------------------------------------------------------ 排版

    private fun computeLayout() {
        if (viewW <= 0) return
        // 只有「适应宽度」：页面宽度就是可用宽度
        baseWidth = max(1f, viewW - 2 * pad.toFloat())
        val asp = aspect
        if (!ready || asp == null) {
            contentZ1 = viewH.toFloat()
            return
        }
        val tops = FloatArray(pageCount)
        var y = topPad.toFloat()
        for (i in 0 until pageCount) {
            tops[i] = y
            y += baseWidth * asp[i] + gap
        }
        pageTopZ1 = tops
        contentZ1 = y - gap + botPad
    }

    /**
     * 缩放刻度变了：按新分辨率重渲染，但不清空旧位图 —— 旧图先按新倍率拉伸顶着，
     * 新分辨率的位图到了再无缝替换，避免缩放时闪白屏。
     */
    private fun updateRenderStep() {
        val step = max(1, Math.round(zoom / RENDER_STEP))
        if (step != renderStep) {
            renderStep = step
            invalidate()
        }
    }

    // ------------------------------------------------------------ 绘制

    override fun onDrawContent(canvas: Canvas) {
        if (!ready) {
            // 基类在 contentReady()==false 时用屏幕坐标调用本方法
            prepareTextPaint(if (night) 0xFFBDBDBD.toInt() else 0xFF666666.toInt())
            drawCenteredMultiline(
                canvas,
                errorMessage ?: "正在加载…",
                viewW / 2f,
                viewH / 2f,
            )
            return
        }
        val tops = pageTopZ1 ?: return
        val asp = aspect ?: return
        val first = firstVisiblePage()
        if (first < 0) return
        // 记下这一帧真正要画哪些页：worker 排到旧任务时据此判断还要不要渲染
        wantFrom = first
        wantTo = first
        for (i in first until pageCount) {
            val topZ1 = tops[i]
            val hZ1 = baseWidth * asp[i]
            val screenTop = topZ1 * zoom - scrollY
            if (screenTop > viewH) break
            if (screenTop + hZ1 * zoom < 0) continue
            wantTo = i
            drawPage(canvas, i, pad.toFloat(), topZ1, baseWidth, hZ1)
        }
    }

    /** 页面圆角：让每一页像一张纸，而不是贴满屏幕的方块。 */
    private fun cardRadius(): Float = 14f * resources.displayMetrics.density

    private fun drawPage(canvas: Canvas, index: Int, left: Float, top: Float, w: Float, h: Float) {
        dstRect.set(left, top, left + w, top + h)
        val r = cardRadius()
        if (isBroken(index)) {
            // 这一页没有可用的页对象，或者渲染失败过：画占位，不再反复重试
            canvas.drawRoundRect(dstRect, r, r, pageBgPaint)
            canvas.drawRoundRect(dstRect, r, r, borderPaint)
            prepareTextPaint(if (night) 0xFF9E9E9E.toInt() else 0xFF888888.toInt())
            val msg = if (isMissing(index)) {
                "第 ${index + 1} 页在文件里缺失"
            } else {
                "第 ${index + 1} 页渲染失败"
            }
            canvas.drawText(msg, left + w / 2f, top + h / 2f, textPaint)
            return
        }
        val bmp = bitmaps?.getOrNull(index)
        val steps = bitmapStep
        val stale = bmp != null && steps != null && steps[index] != renderStep
        if (bmp != null && !bmp.isRecycled) {
            // 旧刻度的位图也先画出来顶着（缩放后临时糊一点），不要让页面变空白
            srcRect.set(0, 0, bmp.width, bmp.height)
            cardClip.reset()
            cardClip.addRoundRect(dstRect, r, r, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(cardClip)
            canvas.drawBitmap(bmp, srcRect, dstRect, pagePaint)
            if (nightMode == NIGHT_DIM) {
                // 暗色模式：不反色（照片、图表保持本色），只把整体压暗
                canvas.drawRect(dstRect, dimPaint)
            }
            canvas.restore()
            if (stale) requestRender(index)
        } else {
            canvas.drawRoundRect(dstRect, r, r, pageBgPaint)
            canvas.drawRoundRect(dstRect, r, r, borderPaint)
            prepareTextPaint(if (night) 0xFF9E9E9E.toInt() else 0xFF888888.toInt())
            canvas.drawText(
                "正在渲染第 ${index + 1} 页…",
                left + w / 2f,
                top + h / 2f,
                textPaint,
            )
            requestRender(index)
        }
    }

    private fun isBroken(index: Int): Boolean {
        val broken = pageBroken ?: return false
        return index >= 0 && index < broken.size && broken[index]
    }

    private fun isMissing(index: Int): Boolean {
        val missing = pageMissing ?: return false
        return index >= 0 && index < missing.size && missing[index]
    }

    /** 渲染失败时把该页标记为坏页，避免「每帧重试 → 永远渲染中」。 */
    private fun markBroken(index: Int) {
        pageBroken?.let { if (index >= 0 && index < it.size) it[index] = true }
    }

    private fun drawCenteredMultiline(canvas: Canvas, msg: String, cx: Float, cy: Float) {
        val lines = msg.split("\n")
        val lh = textPaint.textSize * 1.6f
        var y = cy - (lines.size - 1) * lh / 2f
        for (line in lines) {
            canvas.drawText(line, cx, y, textPaint)
            y += lh
        }
    }

    /** 视口内第一页（返回 -1 表示已经滚过最后一页）。 */
    private fun firstVisiblePage(): Int {
        val tops = pageTopZ1 ?: return -1
        val asp = aspect ?: return -1
        for (i in 0 until pageCount) {
            val bottomZ1 = tops[i] + baseWidth * asp[i]
            if (bottomZ1 * zoom - scrollY > 0) return i
        }
        return -1
    }

    /** 屏幕 y 处是哪一页（落在页间空隙时取最近的一页）。 */
    private fun pageAt(viewY: Float): Int {
        val tops = pageTopZ1 ?: return 0
        val asp = aspect ?: return 0
        if (viewH <= 0) return 0
        val cy = viewY + scrollY
        for (i in 0 until pageCount) {
            val top = tops[i] * zoom
            val bottom = top + baseWidth * asp[i] * zoom
            if (cy >= top && cy < bottom) return i
        }
        var best = 0
        var bestD = Float.MAX_VALUE
        for (i in 0 until pageCount) {
            val center = tops[i] * zoom + baseWidth * asp[i] * zoom / 2f
            val dd = abs(center - cy)
            if (dd < bestD) {
                bestD = dd
                best = i
            }
        }
        return best
    }

    private fun updateCurrentPage() {
        if (!ready || pageTopZ1 == null || viewH <= 0) return
        val p = pageAt(viewH * 0.35f)
        if (p != currentPage) {
            currentPage = p
            pdfListener?.onPageChanged(p, pageCount)
        }
    }

    // ------------------------------------------------------------ 渲染与缓存

    private fun requestRender(index: Int) {
        if (paused) return
        val bms = bitmaps
        val busy = rendering
        if (!ready || bms == null || busy == null) return
        if (index < 0 || index >= pageCount) return
        if (isBroken(index)) return
        if (bms[index] != null && bitmapStep?.getOrNull(index) == renderStep) return
        if (busy[index]) return
        if (baseWidth <= 1) return
        val aspectAtRequest = aspect?.getOrNull(index) ?: return

        busy[index] = true
        val stepAtRequest = renderStep
        val modeAtRequest = nightMode
        val widthAtRequest = baseWidth
        val z = stepAtRequest * RENDER_STEP
        var bw = min(MAX_RENDER_WIDTH.toFloat(), max(64f, widthAtRequest * z)).toInt()
        var bh = max(1, (bw * aspectAtRequest).toInt())
        if (bw.toLong() * bh.toLong() > MAX_RENDER_PIXELS) {
            // 页面又长又大：先降分辨率，别让 Bitmap 分配直接 OOM
            val scale = Math.sqrt(
                MAX_RENDER_PIXELS.toDouble() / (bw.toDouble() * bh.toDouble()),
            )
            bw = max(64, (bw * scale).toInt())
            bh = max(1, (bw * aspectAtRequest).toInt())
        }
        val targetW = bw
        val targetH = bh

        runCatching {
            worker.execute {
                // 排到时先看视口还在不在这一页附近：拖动滚动条时丢弃早已滑过去的页
                if (!stillWanted(index, stepAtRequest)) {
                    ui.post {
                        busy.let { if (index < it.size) it[index] = false }
                        // 万一这期间用户又滑回来了，清标志后需要重绘一次才会重新排队
                        if (RenderWindow.accepts(index, wantFrom, wantTo, RenderWindow.AHEAD)) {
                            invalidate()
                        }
                    }
                    return@execute
                }
                var bmp: Bitmap? = null
                var failed = false
                try {
                    val b = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    synchronized(lock) {
                        val rd = renderer
                        if (rd == null || closed) {
                            runCatching { b.recycle() }
                            bmp = null
                        } else {
                            val p = rd.openPage(index)
                            try {
                                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            } finally {
                                closePage(p)
                            }
                            bmp = b
                        }
                    }
                    bmp?.let { if (modeAtRequest == NIGHT_INVERT) NightFilter.smartInvert(it) }
                } catch (t: Throwable) {
                    failed = true
                    bmp?.let { runCatching { it.recycle() } }
                    bmp = null
                }
                val result = bmp
                ui.post {
                    rendering?.let { if (index < it.size) it[index] = false }
                    if (closed) {
                        result?.let { runCatching { it.recycle() } }
                        return@post
                    }
                    // 校验「请求时的刻度与模式」仍然有效，否则丢弃重来
                    val bmsNow = bitmaps
                    if (result != null && stepAtRequest == renderStep &&
                        modeAtRequest == nightMode && bmsNow != null
                    ) {
                        val old = bmsNow[index]
                        bmsNow[index] = result
                        bitmapStep?.let { if (index < it.size) it[index] = stepAtRequest }
                        cacheBytes += result.byteCount
                        if (old != null && old !== result) {
                            cacheBytes -= old.byteCount
                            // 旧图已从缓存摘掉；缩略图线程若正在缩放它会和 reclaim 共用 bitmapLock
                            reclaim(old)
                        }
                        trimCache(index)
                    } else if (result != null) {
                        runCatching { result.recycle() }
                    }
                    if (failed && !closed) markBroken(index)
                    invalidate()
                }
            }
        }.onFailure {
            busy[index] = false
        }
    }

    private fun stillWanted(index: Int, stepAtRequest: Int): Boolean {
        if (closed) return false
        if (stepAtRequest != renderStep) return false
        return RenderWindow.accepts(index, wantFrom, wantTo, RenderWindow.AHEAD)
    }

    /** 超预算时优先丢掉离当前页最远的缓存。 */
    private fun trimCache(anchor: Int) {
        val bms = bitmaps ?: return
        while (cacheBytes > cacheBudget) {
            var victim = -1
            var worst = -1
            for (i in 0 until pageCount) {
                if (bms[i] == null) continue
                val dist = abs(i - anchor)
                if (dist > worst && dist > 0) {
                    worst = dist
                    victim = i
                }
            }
            if (victim < 0) return
            val victimBmp = bms[victim]
            cacheBytes -= victimBmp?.byteCount ?: 0
            bms[victim] = null
            bitmapStep?.let { if (victim < it.size) it[victim] = -1 }
            // 必须显式回收：Java 堆很小（几 MB）时 GC 不会因这些「只丢引用」的位图而启动，
            // 每页约 19 MB 的 native 位图像素会一直留在进程里（真机上关掉文档后仍残留 140 MB+）。
            reclaim(victimBmp)
        }
    }

    private fun releaseAllBitmaps() {
        recycleBitmaps()
        bitmapStep?.let { steps -> for (i in steps.indices) steps[i] = -1 }
        invalidate()
    }

    /** 丢掉并回收所有缓存的正文位图（夜间切换 / 转屏 / 换文档 / 关闭时调用）。 */
    private fun recycleBitmaps() {
        val bms = bitmaps
        if (bms != null) {
            for (i in bms.indices) {
                val b = bms[i]
                bms[i] = null
                reclaim(b)
            }
        }
        cacheBytes = 0
    }

    /** 安全回收一张已不再被缓存引用的位图；和缩略图线程的缩放共用 bitmapLock。 */
    private fun reclaim(bmp: Bitmap?) {
        if (bmp == null) return
        synchronized(bitmapLock) {
            if (!bmp.isRecycled) runCatching { bmp.recycle() }
        }
    }

    // ------------------------------------------------------------ 文字

    private fun prepareTextPaint(color: Int) {
        textPaint.color = color
        textPaint.typeface = Typeface.DEFAULT
    }

    companion object {
        const val NIGHT_OFF = 0
        const val NIGHT_INVERT = 1
        const val NIGHT_DIM = 2

        /** 单页位图最大渲染宽度：内存与清晰度的折中。 */
        private const val MAX_RENDER_WIDTH = 2000

        /** 单页位图的最大像素数（约 24 MB ARGB），超过就先降分辨率再渲染。 */
        private const val MAX_RENDER_PIXELS = 6L * 1000 * 1000

        private const val CACHE_BUDGET_BYTES = 48L * 1024 * 1024

        /** 位图分辨率量化步长：缩放变化不足一格不重渲染。 */
        private const val RENDER_STEP = 0.25f
    }
}
