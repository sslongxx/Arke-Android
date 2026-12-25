package com.lx.manager.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.lx.manager.core.prefs.ListDensity
import com.lx.manager.core.prefs.ToolbarAction
import com.lx.manager.core.prefs.UiScale

/** 主题模式：跟随系统 / 浅色 / 深色 / 深灰。 */
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
    GRAY("深灰"),
}

/** 该模式在当前系统深浅色下是否按深色底渲染（深灰也属于深色）。 */
fun ThemeMode.prefersDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.GRAY -> true
}

/** 强调色（沿用原版 Arke 的预设；浅/深色各自校正过对比度）。 */
enum class ArkeAccent(
    val id: String,
    val label: String,
    val light: Long,
    val onLight: Long,
    val dark: Long,
    val onDark: Long,
    val swatch: Long,
) {
    ORANGE("orange", "琥珀橙", 0xFFC2410C, 0xFFFFFFFF, 0xFFFB923C, 0xFF1A0F0A, 0xFFC2410C),
    BLUE("blue", "蓝", 0xFF0F71C4, 0xFFFFFFFF, 0xFF1C85E2, 0xFF091018, 0xFF0078D4),
    INDIGO("indigo", "靛青", 0xFF5B5FC7, 0xFFFFFFFF, 0xFF7178E2, 0xFF0D0F18, 0xFF5B5FC7),
    PURPLE("purple", "紫", 0xFF8E4EC6, 0xFFFFFFFF, 0xFFA364DE, 0xFF120D16, 0xFF8E4EC6),
    PINK("pink", "粉", 0xFFCB2681, 0xFFFFFFFF, 0xFFE34095, 0xFF160C10, 0xFFD6338A),
    RED("red", "红", 0xFFCF3237, 0xFFFFFFFF, 0xFFE74A4A, 0xFF170C0B, 0xFFD13438),
    AMBER("amber", "琥珀", 0xFF9B6208, 0xFFFFFFFF, 0xFFC27C0E, 0xFF150E06, 0xFFC27C0E),
    GREEN("green", "绿", 0xFF1E7F2E, 0xFFFFFFFF, 0xFF379342, 0xFF0A120A, 0xFF2E8B3A),
    TEAL("teal", "青", 0xFF0C7B7B, 0xFFFFFFFF, 0xFF1C9090, 0xFF051212, 0xFF0E8A8A),
    GRAPHITE("graphite", "石墨", 0xFF627277, 0xFFFFFFFF, 0xFF75858A, 0xFF051215, 0xFF69797E),
    ;

    companion object {
        val default: ArkeAccent = ORANGE
        fun byId(id: String?): ArkeAccent = entries.firstOrNull { it.id == id } ?: default
    }
}

/** 原版 Arke 的语义色（浅/深两套 Palette + 强调色叠加）。 */
@Immutable
data class ArkeColors(
    val dark: Boolean,
    val ground: Color,
    val paper: Color,
    val overlay: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val subtle: Color,
    val disabled: Color,
    val line: Color,
    val lineStrong: Color,
    val wash: Color,
    val washStrong: Color,
    val signal: Color,
    val onSignal: Color,
    val signalWash: Color,
    val signalTint: Color,
    val activePaperTint: Color,
    val activePaper: Color,
    val selectedRow: Color,
    val selectedRowInactive: Color,
    val foundWash: Color,
    val danger: Color,
    val dangerSurface: Color,
    val dangerWash: Color,
    val synced: Color,
) {
    /** 列表中选中行的底色：当前活动栏用强调色淡底，非活动栏用中性淡底（原版 list_selection）。 */
    fun listSelection(active: Boolean = true): Color = if (active) selectedRow else selectedRowInactive
}

/** 文件夹图标的琥珀色分层（原版 folder_colors / folder_depth_colors，浅深相同）。 */
object ArkeFolder {
    val back = Color(0xFFDE9C31)
    val front = Color(0xFFF5C755)
    val deep = Color(0xFFDA942C)
    val lip = Color(0xFFFAE39F)
    val paper = Color(0xFFFDFDFD)
}

private val LocalArkeColors = staticCompositionLocalOf<ArkeColors> {
    error("ArkeColors not provided; wrap content in ArkeTheme")
}

private val LocalArkeListDensity = staticCompositionLocalOf { ListDensity.STANDARD }

private val LocalArkeShowThumbnails = staticCompositionLocalOf { true }

private val LocalArkeToolbarActions = staticCompositionLocalOf { ToolbarAction.defaultList }

object Arke {
    val colors: ArkeColors
        @Composable get() = LocalArkeColors.current

    /** 当前列表密度（紧凑 / 标准 / 舒适）。 */
    val listDensity: ListDensity
        @Composable get() = LocalArkeListDensity.current

    /** 是否显示图片 / 视频 / PDF 缩略图。 */
    val showThumbnails: Boolean
        @Composable get() = LocalArkeShowThumbnails.current

    /** 顶栏右侧显示的工具栏动作（用户可在设置里勾选）。 */
    val toolbarActions: List<ToolbarAction>
        @Composable get() = LocalArkeToolbarActions.current
}

fun buildArkeColors(
    dark: Boolean,
    accent: ArkeAccent = ArkeAccent.default,
    gray: Boolean = false,
): ArkeColors {
    // 深灰主题：比深色更浅、更低对比的一组中性灰，长时间看图或亮环境使用。
    val ink = Color(
        when {
            gray -> 0xFFDEDEDE
            dark -> 0xFFCDD0D5
            else -> 0xFF1B1B1B
        },
    )
    val ground = Color(
        when {
            gray -> 0xFF222222
            dark -> 0xFF101012
            else -> 0xFFF3F3F3
        },
    )
    val paper = Color(
        when {
            gray -> 0xFF2C2C2C
            dark -> 0xFF18191B
            else -> 0xFFFBFBFB
        },
    )
    val overlay = Color(
        when {
            gray -> 0xFF383838
            dark -> 0xFF222326
            else -> 0xFFFFFFFF
        },
    )
    val signal = Color(if (dark) accent.dark else accent.light)
    val onSignal = Color(if (dark) accent.onDark else accent.onLight)
    val danger = Color(if (dark) 0xFFF07A8C else 0xFFC4314B)
    val dangerSurface = Color(
        when {
            gray -> 0xFF3B2528
            dark -> 0xFF331E20
            else -> 0xFFFDE7E9
        },
    )
    val mutedAlpha = if (dark) 0.77f else 0.78f
    val subtleAlpha = if (dark) 0.58f else 0.63f
    val disabledAlpha = if (dark) 0.34f else 0.36f
    val lineAlpha = if (dark) 0.08f else 0.10f
    val lineStrongAlpha = if (dark) 0.16f else 0.22f
    val washAlpha = 0.045f
    val washStrongAlpha = 0.08f
    val signalWashAlpha = if (dark) 0.10f else 0.12f
    val selectedAlpha = if (dark) 0.20f else 0.12f
    val inactiveSelectedAlpha = if (dark) 0.11f else 0.10f
    val card = if (dark) lerp(paper, Color.White, 0.045f) else lerp(paper, Color.White, 0.8f)
    return ArkeColors(
        dark = dark,
        ground = ground,
        paper = paper,
        overlay = overlay,
        card = card,
        ink = ink,
        muted = ink.copy(alpha = mutedAlpha),
        subtle = ink.copy(alpha = subtleAlpha),
        disabled = ink.copy(alpha = disabledAlpha),
        line = ink.copy(alpha = lineAlpha),
        lineStrong = ink.copy(alpha = lineStrongAlpha),
        wash = ink.copy(alpha = washAlpha),
        washStrong = ink.copy(alpha = washStrongAlpha),
        signal = signal,
        onSignal = onSignal,
        signalWash = signal.copy(alpha = signalWashAlpha),
        signalTint = signal.copy(alpha = if (dark) 0.10f else 0.07f),
        activePaperTint = signal.copy(alpha = if (dark) 0.05f else 0.035f),
        activePaper = lerp(paper, signal, if (dark) 0.05f else 0.035f),
        selectedRow = lerp(paper, signal, selectedAlpha),
        selectedRowInactive = lerp(paper, ink, inactiveSelectedAlpha),
        foundWash = signal.copy(alpha = 0.24f),
        danger = danger,
        dangerSurface = dangerSurface,
        dangerWash = danger.copy(alpha = if (dark) 0.30f else 0.18f),
        synced = Color(if (dark) 0xFF6CCB5F else 0xFF107C10),
    )
}

private val ArkeTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

private val ArkeShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

private fun materialScheme(c: ArkeColors) = if (!c.dark) {
    lightColorScheme(
        primary = c.signal,
        onPrimary = c.onSignal,
        primaryContainer = c.selectedRow,
        onPrimaryContainer = c.ink,
        secondary = c.signal,
        onSecondary = c.onSignal,
        secondaryContainer = c.selectedRow,
        onSecondaryContainer = c.ink,
        tertiary = c.signal,
        onTertiary = c.onSignal,
        tertiaryContainer = c.signalWash,
        onTertiaryContainer = c.ink,
        background = c.ground,
        onBackground = c.ink,
        surface = c.paper,
        onSurface = c.ink,
        surfaceVariant = c.card,
        onSurfaceVariant = c.muted,
        surfaceContainerLowest = c.overlay,
        surfaceContainerLow = c.paper,
        surfaceContainer = c.overlay,
        surfaceContainerHigh = c.overlay,
        surfaceContainerHighest = c.overlay,
        outline = c.lineStrong,
        outlineVariant = c.line,
        error = c.danger,
        onError = Color.White,
        errorContainer = c.dangerSurface,
        onErrorContainer = c.ink,
        inverseSurface = c.overlay,
        inverseOnSurface = c.ink,
        inversePrimary = c.signal,
        scrim = Color(0xFF000000),
    )
} else {
    darkColorScheme(
        primary = c.signal,
        onPrimary = c.onSignal,
        primaryContainer = c.selectedRow,
        onPrimaryContainer = c.ink,
        secondary = c.signal,
        onSecondary = c.onSignal,
        secondaryContainer = c.selectedRow,
        onSecondaryContainer = c.ink,
        tertiary = c.signal,
        onTertiary = c.onSignal,
        tertiaryContainer = c.signalWash,
        onTertiaryContainer = c.ink,
        background = c.ground,
        onBackground = c.ink,
        surface = c.paper,
        onSurface = c.ink,
        surfaceVariant = c.card,
        onSurfaceVariant = c.muted,
        surfaceContainerLowest = c.overlay,
        surfaceContainerLow = c.paper,
        surfaceContainer = c.overlay,
        surfaceContainerHigh = c.overlay,
        surfaceContainerHighest = c.overlay,
        outline = c.lineStrong,
        outlineVariant = c.line,
        error = c.danger,
        onError = Color(0xFF1A0F0A),
        errorContainer = c.dangerSurface,
        onErrorContainer = c.ink,
        inverseSurface = c.overlay,
        inverseOnSurface = c.ink,
        inversePrimary = c.signal,
        scrim = Color(0xFF000000),
    )
}

@Composable
fun ArkeTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accentId: String = ArkeAccent.default.id,
    uiScale: UiScale = UiScale.STANDARD,
    listDensity: ListDensity = ListDensity.STANDARD,
    showThumbnails: Boolean = true,
    toolbarActions: List<ToolbarAction> = ToolbarAction.defaultList,
    content: @Composable () -> Unit,
) {
    val dark = mode.prefersDark(isSystemInDarkTheme())
    val accent = ArkeAccent.byId(accentId)
    val colors = buildArkeColors(dark, accent, gray = mode == ThemeMode.GRAY)
    val scheme = materialScheme(colors)

    val view = LocalView.current
    val context = LocalContext.current
    if (!view.isInEditMode) {
        SideEffect {
            (context as? Activity)?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }

    // 界面字号只缩放文字（sp 使用 fontScale），图标与 dp 间距保持原尺寸；系统字体大小仍叠加生效。
    val baseDensity = LocalDensity.current
    val density = if (uiScale == UiScale.STANDARD) {
        baseDensity
    } else {
        Density(baseDensity.density, baseDensity.fontScale * uiScale.factor)
    }

    CompositionLocalProvider(
        LocalArkeColors provides colors,
        LocalArkeListDensity provides listDensity,
        LocalArkeShowThumbnails provides showThumbnails,
        LocalArkeToolbarActions provides toolbarActions,
        LocalDensity provides density,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ArkeTypography,
            shapes = ArkeShapes,
            content = content,
        )
    }
}
