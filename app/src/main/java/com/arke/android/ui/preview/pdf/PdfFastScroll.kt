package com.arke.android.ui.preview.pdf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** 快速滚动条的纯几何计算（移植自轻阅 FastScrollGeometry）。 */
object FastScrollGeometry {
    fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v

    fun thumbHeight(viewH: Float, contentH: Float, trackH: Float, minThumbH: Float): Float {
        if (trackH <= 0f) return 0f
        if (contentH <= 0f || viewH <= 0f) return trackH
        val minH = minOf(minThumbH, trackH)
        val h = trackH * viewH / contentH
        return maxOf(minH, minOf(trackH, h))
    }

    fun thumbTop(progress: Float, trackTop: Float, trackH: Float, thumbH: Float): Float {
        val span = trackH - thumbH
        if (span <= 0f) return trackTop
        return trackTop + span * clamp01(progress)
    }

    fun progressAt(y: Float, trackTop: Float, trackH: Float, thumbH: Float): Float {
        val span = trackH - thumbH
        if (span <= 0f) return 0f
        return clamp01((y - trackTop - thumbH / 2f) / span)
    }
}

/** 右侧快速滚动条的绘制：轨道 + 滑块 + 拖动气泡（移植自轻阅 FastScrollPainter）。 */
class FastScrollPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
    }
    private val rect = RectF()

    fun draw(
        canvas: Canvas,
        viewW: Float,
        viewH: Float,
        trackTop: Float,
        trackH: Float,
        thumbTop: Float,
        thumbH: Float,
        density: Float,
        dragging: Boolean,
        night: Boolean,
        alpha: Float,
        label: String?,
    ) {
        if (trackH <= 0f || thumbH <= 0f) return

        val trackW = density * 5f
        val thumbW = density * (if (dragging) 9f else 8f)
        val cx = viewW - density * 6f - trackW / 2f

        fill.color = withAlpha(if (night) 0xFFFFFF else 0x0A1020, alpha * 0.20f)
        rect.set(cx - trackW / 2f, trackTop, cx + trackW / 2f, trackTop + trackH)
        canvas.drawRoundRect(rect, trackW / 2f, trackW / 2f, fill)

        fill.color = withAlpha(if (night) 0xFFFFFF else 0x2A2F37, maxOf(0.6f, alpha))
        rect.set(cx - thumbW / 2f, thumbTop, cx + thumbW / 2f, thumbTop + thumbH)
        canvas.drawRoundRect(rect, thumbW / 2f, thumbW / 2f, fill)

        if (dragging) {
            drawBubble(canvas, viewW, viewH, thumbTop, thumbH, density, night, label.orEmpty())
        }
    }

    private fun drawBubble(
        canvas: Canvas,
        viewW: Float,
        viewH: Float,
        thumbTop: Float,
        thumbH: Float,
        density: Float,
        night: Boolean,
        label: String,
    ) {
        textPaint.textSize = density * 13f
        fill.color = if (night) 0xFFE9EBEE.toInt() else 0xE6212224.toInt()
        textPaint.color = if (night) 0xFF15171A.toInt() else 0xFFFFFFFF.toInt()
        val fm = textPaint.fontMetrics

        val padH = density * 10f
        val padV = density * 5f
        val bw = textPaint.measureText(label) + 2 * padH
        val bh = (fm.descent - fm.ascent) + 2 * padV
        var right = viewW - density * 16f
        var left = right - bw
        var top = thumbTop + thumbH / 2f - bh / 2f
        top = maxOf(density * 4f, minOf(top, viewH - bh - density * 4f))
        if (left < density * 4f) {
            left = density * 4f
            right = left + bw
        }

        rect.set(left, top, right, top + bh)
        canvas.drawRoundRect(rect, density * 8f, density * 8f, fill)
        canvas.drawText(label, left + padH, top + padV - fm.ascent, textPaint)
    }

    companion object {
        fun labelFor(label: String?, progress: Float): String =
            if (!label.isNullOrEmpty()) label else "${Math.round(progress * 100)}%"

        private fun withAlpha(rgb: Int, alpha: Float): Int {
            val a = (FastScrollGeometry.clamp01(alpha) * 255f + 0.5f).toInt()
            return (a shl 24) or (rgb and 0xFFFFFF)
        }
    }
}

/**
 * 「这一页现在还值不值得渲染」的判定（移植自轻阅 RenderWindow）。
 * 拖动滚动条时视口每帧都在换页，队列里积压的任务排到时先看一眼视口还在不在它附近。
 */
object RenderWindow {
    const val AHEAD = 1

    fun accepts(index: Int, from: Int, to: Int, ahead: Int): Boolean {
        if (from < 0 || to < from) return true
        return index >= from - ahead && index <= to + ahead
    }
}
