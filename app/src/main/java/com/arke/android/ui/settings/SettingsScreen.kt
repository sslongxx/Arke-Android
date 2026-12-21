package com.arke.android.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.prefs.AppSettings
import com.arke.android.core.prefs.PdfReaderChoice
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeAccent
import com.arke.android.ui.theme.ArkeCard
import com.arke.android.ui.theme.ArkeCardHeading
import com.arke.android.ui.theme.ArkePaper
import com.arke.android.ui.theme.ThemeMode
import com.arke.android.ui.theme.buildArkeColors

/**
 * 设置页（仿原版 Arke Settings）：frame 上的“纸页” + 卡片分组。
 * 目前包含外观（主题模式、强调色）和 PDF 阅读器。
 */
@Composable
fun SettingsScreen(
    mode: ThemeMode,
    accentId: String,
    onModeChange: (ThemeMode) -> Unit,
    onAccentChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val c = Arke.colors
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    var reader by remember { mutableStateOf(settings.pdfReader) }
    val systemDark = isSystemInDarkTheme()
    val accent = ArkeAccent.byId(accentId)

    BackHandler(onBack = onClose)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.ground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    painter = painterResource(R.drawable.ic_arke_arrow_left),
                    contentDescription = "返回",
                    tint = c.ink,
                )
            }
            Text(
                text = "设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = c.ink,
            )
        }
        ArkePaper(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "外观",
                    style = MaterialTheme.typography.headlineMedium,
                    color = c.ink,
                    modifier = Modifier.padding(bottom = 2.dp),
                )

                ArkeCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ArkeCardHeading("主题模式")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ThemeMode.entries.forEach { option ->
                                val selected = option == mode
                                val previewDark = when (option) {
                                    ThemeMode.SYSTEM -> systemDark
                                    ThemeMode.LIGHT -> false
                                    ThemeMode.DARK -> true
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onModeChange(option)
                                        }
                                        .padding(vertical = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ThemePreviewTile(
                                        dark = previewDark,
                                        accent = accent,
                                        selected = selected,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) c.ink else c.muted,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        Text(
                            text = "浅色与深色沿用原版 Arke 的配色；标签页、纸页与列表选中底色会一起切换。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.subtle,
                        )
                    }
                }

                ArkeCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ArkeCardHeading("强调色 · ${accent.label}")
                        val entries = ArkeAccent.entries
                        entries.chunked(5).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                row.forEach { item ->
                                    val selected = item.id == accentId
                                    val swatch = Color(
                                        if (systemDark) item.dark else item.swatch,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .clickable { onAccentChange(item.id) }
                                            .padding(5.dp)
                                            .border(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = if (selected) c.signal else c.line,
                                                shape = CircleShape,
                                            )
                                            .padding(3.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_arke_check),
                                                contentDescription = "${item.label}（已选）",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = "选中行、进度条与主要按钮会换用强调色；文字对比度按浅/深色分别校正。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.subtle,
                        )
                    }
                }

                ArkeCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ArkeCardHeading("PDF 阅读器")
                        PdfReaderChoice.entries.forEach { choice ->
                            val selected = reader == choice
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        reader = choice
                                        settings.pdfReader = choice
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = selected, onClick = {
                                    reader = choice
                                    settings.pdfReader = choice
                                })
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 4.dp),
                                ) {
                                    Text(
                                        text = choice.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = c.ink,
                                    )
                                    Text(
                                        text = choice.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.muted,
                                    )
                                }
                            }
                        }
                        Text(
                            text = "选择后，下次打开 PDF 时生效。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.subtle,
                        )
                    }
                }

                ArkeCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ArkeCardHeading("关于")
                        Text(
                            text = "Arke Android 0.10.2",
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.ink,
                        )
                        Text(
                            text = "配色、字体规则、文件图标与界面图标来自 Koimsurai/Arke（AGPL-3.0）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                        Text(
                            text = "轻阅版 PDF 阅读器来自 sslongxx/qingyue（MIT）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** 设置里的主题小预览：一块迷你窗口（frame + paper + 选中行）。 */
@Composable
private fun ThemePreviewTile(
    dark: Boolean,
    accent: ArkeAccent,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = buildArkeColors(dark, accent)
    val outer = if (selected) Arke.colors.signal else Arke.colors.line
    Box(
        modifier = modifier
            .aspectRatio(1.35f)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.ground)
            .border(if (selected) 2.dp else 1.dp, outer, RoundedCornerShape(8.dp))
            .padding(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(4.dp))
                .background(colors.paper),
        ) {
            Column(
                modifier = Modifier
                    .width(16.dp)
                    .fillMaxSize()
                    .background(colors.ground)
                    .padding(top = 5.dp, start = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    Modifier
                        .size(5.dp)
                        .background(colors.signal, CircleShape),
                )
                Box(
                    Modifier
                        .height(2.dp)
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                        .background(colors.subtle, RoundedCornerShape(1.dp)),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 5.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .background(colors.selectedRow, RoundedCornerShape(2.dp)),
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.8f)
                        .height(3.dp)
                        .background(colors.muted, RoundedCornerShape(1.5.dp)),
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.62f)
                        .height(3.dp)
                        .background(colors.muted.copy(alpha = colors.muted.alpha * 0.7f), RoundedCornerShape(1.5.dp)),
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.72f)
                        .height(3.dp)
                        .background(colors.muted.copy(alpha = colors.muted.alpha * 0.7f), RoundedCornerShape(1.5.dp)),
                )
            }
        }
    }
}
