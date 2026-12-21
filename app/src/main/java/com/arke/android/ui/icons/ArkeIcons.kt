package com.arke.android.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.storage.Entry
import com.arke.android.core.files.FileKind
import com.arke.android.core.files.fileKindOf
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeFolder

/** 一条列表/网格项目对应的文件图标：预先画好的键，或“未知类型”的扩展名字母。 */
data class ArkeFileLook(val key: String, val label: String = "") {
    val short: String get() = label.take(3)
}

private const val LABEL_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+#{}<>/"

internal fun arkeFileLookOf(name: String, isDirectory: Boolean): ArkeFileLook {
    if (isDirectory) return ArkeFileLook("folder")
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext.isEmpty()) return ArkeFileLook("blank")
    ARKE_EXT_ICON_KEY[ext]?.let { return ArkeFileLook(it) }
    val kind = fileKindOf(name)
    return when (kind) {
        FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO, FileKind.RAW, FileKind.SVG,
        FileKind.TEXT, FileKind.PDF, FileKind.EPUB, FileKind.OFFICE -> {
            ARKE_KIND_ICON_KEY[kind.name.lowercase()]?.let { return ArkeFileLook(it) }
            ArkeFileLook("blank")
        }

        FileKind.ARCHIVE -> ArkeFileLook("archive_tar")
        FileKind.UNKNOWN -> {
            if (ext.length > 4) return ArkeFileLook("blank")
            val label = ext.uppercase()
            if (label.any { it !in LABEL_CHARS }) ArkeFileLook("blank") else ArkeFileLook("unknown", label)
        }
    }
}

/** 原版 3×5 像素字模（小图标 flap 上的扩展名字母）。 */
private val PIXELS: Map<Char, Int> = mapOf(
    '0' to 11114, 'O' to 11114, '1' to 11415, '2' to 25255, '3' to 25230, '4' to 23497,
    '5' to 31118, '6' to 14762, '7' to 29266, '8' to 10922, '9' to 10958, 'A' to 11245,
    'B' to 27566, 'C' to 14627, 'D' to 27502, 'E' to 31143, 'F' to 31140, 'G' to 14699,
    'H' to 23533, 'I' to 29847, 'J' to 4714, 'K' to 23469, 'L' to 18727, 'M' to 24557,
    'N' to 27501, 'P' to 27556, 'Q' to 11123, 'R' to 27565, 'S' to 14478, 'T' to 29842,
    'U' to 23407, 'V' to 23402, 'W' to 23549, 'X' to 23213, 'Y' to 23186, 'Z' to 29351,
    '+' to 1488, '#' to 24445, '{' to 13715, '}' to 25814, '<' to 5393, '>' to 17492,
    '/' to 4772,
)

/** 原版文件类型的彩色图标（小图标 24dp 网格 / 大图标 48dp 网格）。 */
@Composable
fun ArkeFileIcon(
    name: String,
    large: Boolean,
    modifier: Modifier = Modifier,
) {
    val look = remember(name) { arkeFileLookOf(name, isDirectory = false) }
    val res = ARKE_FILE_ICON_RES[look.key + if (large) "#l" else ""]
        ?: R.drawable.ic_arke_f_blank_s
    if (!large && look.label.isNotEmpty()) {
        Box(modifier = modifier) {
            Image(
                painter = painterResource(res),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
            PixelLetters(look.short, modifier = Modifier.fillMaxSize())
        }
    } else {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            modifier = modifier,
        )
    }
}

@Composable
private fun PixelLetters(text: String, modifier: Modifier = Modifier) {
    val codePoints = remember(text) { text.mapNotNull { PIXELS[it] } }
    if (codePoints.isEmpty()) return
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 16f
        val wide = codePoints.size * 4 - 1
        var x = 8 - wide / 2
        for (bits in codePoints) {
            for (row in 0 until 5) {
                for (col in 0 until 3) {
                    if ((bits shr ((4 - row) * 3 + (2 - col))) and 1 == 1) {
                        drawRect(
                            color = Color.White,
                            topLeft = Offset((x + col) * unit, (9 + row) * unit),
                            size = Size(unit, unit),
                        )
                    }
                }
            }
            x += 4
        }
    }
}

/** 原版 Arke 的琥珀色文件夹图标：列表用小号两层，网格/预览用大号四层。 */
@Composable
fun ArkeFolderIcon(
    large: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    Box(modifier = modifier.size(size)) {
        if (large) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder_lg_back),
                contentDescription = null,
                tint = ArkeFolder.deep,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder_lg_paper),
                contentDescription = null,
                tint = ArkeFolder.paper,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder_lg_front),
                contentDescription = null,
                tint = ArkeFolder.front,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder_lg_lip),
                contentDescription = null,
                tint = ArkeFolder.lip,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder_back),
                contentDescription = null,
                tint = ArkeFolder.back,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder_front),
                contentDescription = null,
                tint = ArkeFolder.front,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 列表/网格里一条项目的完整图标：文件夹、存储位置或按类型着色的文件图标。 */
@Composable
fun ArkeEntryIcon(
    entry: Entry,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    large: Boolean = false,
) {
    when {
        entry.isDirectory && entry.requiresAllFilesAccess -> Icon(
            painter = painterResource(R.drawable.ic_arke_drive),
            contentDescription = null,
            tint = Arke.colors.muted,
            modifier = modifier.size(size),
        )

        entry.isDirectory -> ArkeFolderIcon(large = large, modifier = modifier, size = size)

        else -> ArkeFileIcon(
            name = entry.name,
            large = large,
            modifier = modifier.size(size),
        )
    }
}

/** 供非 Entry 场景（压缩包内部条目、回收站条目）按名字取图标。 */
@Composable
fun ArkeNameIcon(
    name: String,
    isDirectory: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    large: Boolean = false,
) {
    if (isDirectory) {
        ArkeFolderIcon(large = large, modifier = modifier, size = size)
    } else {
        ArkeFileIcon(name = name, large = large, modifier = modifier.size(size))
    }
}
