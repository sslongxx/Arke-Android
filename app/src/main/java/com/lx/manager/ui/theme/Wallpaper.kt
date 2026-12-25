package com.lx.manager.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.lx.manager.core.media.Wallpaper

/** 按设置里的路径异步解码背景图；null 表示没有设置或读取失败。 */
@Composable
fun rememberWallpaper(path: String?): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = Wallpaper.loadBitmap(context, path)?.asImageBitmap()
    }
    return bitmap
}
