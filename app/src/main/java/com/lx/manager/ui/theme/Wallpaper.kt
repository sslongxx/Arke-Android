package com.lx.manager.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.lx.manager.core.media.Wallpaper

/** 按设置里的路径异步解码自定义背景图；未设置或读取失败时回退到内置默认背景。 */
@Composable
fun rememberWallpaper(path: String?): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        val custom = if (path.isNullOrBlank()) null else Wallpaper.loadBitmap(context, path)
        value = (custom ?: Wallpaper.loadDefaultBitmap(context))?.asImageBitmap()
    }
    return bitmap
}
