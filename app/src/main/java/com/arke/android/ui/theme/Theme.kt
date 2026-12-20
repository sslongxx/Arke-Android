package com.arke.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 沿用 Arke 主色（橙 #C2410C）的暖色系，其余留默认。
private val LightColors = lightColorScheme(
    primary = Color(0xFFC2410C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0CC),
    onPrimaryContainer = Color(0xFF7C2D12),
    secondary = Color(0xFF78716C),
    secondaryContainer = Color(0xFFF5EDE6),
    onSecondaryContainer = Color(0xFF44403C),
    background = Color(0xFFFFFDFB),
    onBackground = Color(0xFF1C1917),
    surface = Color(0xFFFFFDFB),
    onSurface = Color(0xFF1C1917),
    surfaceVariant = Color(0xFFF5EFEA),
    onSurfaceVariant = Color(0xFF57534E),
    outline = Color(0xFFD6CEC7),
    outlineVariant = Color(0xFFEDE5DF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFB923C),
    onPrimary = Color(0xFF3A1604),
    primaryContainer = Color(0xFF5A2A10),
    onPrimaryContainer = Color(0xFFFFD9BF),
    secondary = Color(0xFFA8A29E),
    secondaryContainer = Color(0xFF2E2824),
    onSecondaryContainer = Color(0xFFE7E2DD),
    background = Color(0xFF171412),
    onBackground = Color(0xFFECE8E4),
    surface = Color(0xFF171412),
    onSurface = Color(0xFFECE8E4),
    surfaceVariant = Color(0xFF241E1A),
    onSurfaceVariant = Color(0xFFC7C0BA),
    outline = Color(0xFF3D342E),
    outlineVariant = Color(0xFF2C2521),
)

@Composable
fun ArkeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
