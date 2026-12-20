package com.arke.android.ui.preview.pdf

import android.graphics.Bitmap

/**
 * 夜间模式的像素级处理（移植自轻阅 NightFilter）。
 *
 * 逐像素判断色度（max-min）：
 * - 近似灰阶的像素（黑字、白底、灰线）→ 反色，变成白字黑底；
 * - 有彩色的像素（照片、图表、彩色文字）→ 原样保留。
 * 逐行处理，避免为整页再分配一份 int[]。
 */
object NightFilter {
    private const val CHROMA_THRESHOLD = 30

    /** 就地做智能反色，返回处理耗时（毫秒）。 */
    fun smartInvert(bmp: Bitmap?): Long {
        if (bmp == null || bmp.isRecycled) return 0L
        val start = System.currentTimeMillis()
        val w = bmp.width
        val h = bmp.height
        val row = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            var changed = false
            for (i in 0 until w) {
                val c = row[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val max = maxOf(r, g, b)
                val min = minOf(r, g, b)
                if (max - min <= CHROMA_THRESHOLD) {
                    val n = (c and 0xFF000000.toInt()) or
                        ((255 - r) shl 16) or ((255 - g) shl 8) or (255 - b)
                    if (n != c) {
                        row[i] = n
                        changed = true
                    }
                }
            }
            if (changed) bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
        return System.currentTimeMillis() - start
    }
}
