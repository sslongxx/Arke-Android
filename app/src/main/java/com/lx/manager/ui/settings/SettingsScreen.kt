package com.lx.manager.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lx.manager.R
import com.lx.manager.core.prefs.ListDensity
import com.lx.manager.core.prefs.PdfReaderChoice
import com.lx.manager.core.prefs.ToolbarAction
import com.lx.manager.core.prefs.UiScale
import com.lx.manager.core.prefs.ViewMode
import com.lx.manager.core.prefs.WallpaperScrim
import com.lx.manager.ui.theme.Arke
import com.lx.manager.ui.theme.ArkePaper
import com.lx.manager.ui.theme.ThemeMode

/** 设置分组：手机上按顺序全部展示，宽屏（≥ 720dp）左侧导航、右侧只显示当前分组。 */
private enum class SettingsTab(val label: String, val icon: Int) {
    APPEARANCE("外观", R.drawable.ic_arke_theme),
    BROWSING("浏览", R.drawable.ic_arke_folder),
    TOOLS("工具", R.drawable.ic_arke_settings),
    ABOUT("关于", R.drawable.ic_arke_info),
}

/**
 * 设置页（仿原版 Arke Settings）：frame 上的“纸页” + 卡片分组。
 * 手机和平板竖屏单列滚动；平板横屏与宽屏拆成左侧分组导航 + 右侧内容。
 */
@Composable
fun SettingsScreen(
    values: SettingsValues,
    onModeChange: (ThemeMode) -> Unit,
    onAccentChange: (String) -> Unit,
    onUiScaleChange: (UiScale) -> Unit,
    onListDensityChange: (ListDensity) -> Unit,
    onPickWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onWallpaperScrimChange: (WallpaperScrim) -> Unit,
    onDefaultViewChange: (ViewMode) -> Unit,
    onShowHiddenChange: (Boolean) -> Unit,
    onShowThumbnailsChange: (Boolean) -> Unit,
    onTabletAutoDualChange: (Boolean) -> Unit,
    onToolbarActionsChange: (List<ToolbarAction>) -> Unit,
    onPdfReaderChange: (PdfReaderChoice) -> Unit,
    onRebuildIndex: () -> Unit,
    onOpenTree: () -> Unit,
    onOpenRemotes: () -> Unit,
    onOpenAbout: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Arke.colors
    val systemDark = isSystemInDarkTheme()

    BackHandler(onBack = onClose)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.ground),
    ) {
        if (maxWidth >= 720.dp) {
            var tab by rememberSaveable { mutableStateOf(SettingsTab.APPEARANCE) }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Column(
                    modifier = Modifier
                        .width(232.dp)
                        .fillMaxHeight()
                        .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 2.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arke_arrow_left),
                                contentDescription = "返回",
                                tint = c.ink,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "设置",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.ink,
                        )
                    }
                    SettingsTab.entries.forEach { item ->
                        val selected = item == tab
                        val shape = RoundedCornerShape(8.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(shape)
                                .background(if (selected) c.overlay else Color.Transparent)
                                .then(if (selected) Modifier.border(1.dp, c.line, shape) else Modifier)
                                .clickable { tab = item }
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(item.icon),
                                contentDescription = null,
                                tint = if (selected) c.signal else c.muted,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) c.ink else c.muted,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "AAA奶蛙管理器 ${values.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.subtle,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                ArkePaper(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(top = 4.dp, end = 6.dp, bottom = 4.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        SettingsContent(
                            only = tab,
                            values = values,
                            systemDark = systemDark,
                            onModeChange = onModeChange,
                            onAccentChange = onAccentChange,
                            onUiScaleChange = onUiScaleChange,
                            onListDensityChange = onListDensityChange,
                            onPickWallpaper = onPickWallpaper,
                            onRemoveWallpaper = onRemoveWallpaper,
                            onWallpaperScrimChange = onWallpaperScrimChange,
                            onDefaultViewChange = onDefaultViewChange,
                            onShowHiddenChange = onShowHiddenChange,
                            onShowThumbnailsChange = onShowThumbnailsChange,
                            onTabletAutoDualChange = onTabletAutoDualChange,
                            onToolbarActionsChange = onToolbarActionsChange,
                            onPdfReaderChange = onPdfReaderChange,
                            onRebuildIndex = onRebuildIndex,
                            onOpenTree = onOpenTree,
                            onOpenRemotes = onOpenRemotes,
                            onOpenAbout = onOpenAbout,
                            modifier = Modifier
                                .widthIn(max = 760.dp)
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 28.dp, vertical = 24.dp),
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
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
                    SettingsContent(
                        only = null,
                        values = values,
                        systemDark = systemDark,
                        onModeChange = onModeChange,
                        onAccentChange = onAccentChange,
                        onUiScaleChange = onUiScaleChange,
                        onListDensityChange = onListDensityChange,
                        onPickWallpaper = onPickWallpaper,
                        onRemoveWallpaper = onRemoveWallpaper,
                        onWallpaperScrimChange = onWallpaperScrimChange,
                        onDefaultViewChange = onDefaultViewChange,
                        onShowHiddenChange = onShowHiddenChange,
                        onShowThumbnailsChange = onShowThumbnailsChange,
                        onTabletAutoDualChange = onTabletAutoDualChange,
                        onToolbarActionsChange = onToolbarActionsChange,
                        onPdfReaderChange = onPdfReaderChange,
                        onRebuildIndex = onRebuildIndex,
                        onOpenTree = onOpenTree,
                        onOpenRemotes = onOpenRemotes,
                        onOpenAbout = onOpenAbout,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsContent(
    only: SettingsTab?,
    values: SettingsValues,
    systemDark: Boolean,
    onModeChange: (ThemeMode) -> Unit,
    onAccentChange: (String) -> Unit,
    onUiScaleChange: (UiScale) -> Unit,
    onListDensityChange: (ListDensity) -> Unit,
    onPickWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onWallpaperScrimChange: (WallpaperScrim) -> Unit,
    onDefaultViewChange: (ViewMode) -> Unit,
    onShowHiddenChange: (Boolean) -> Unit,
    onShowThumbnailsChange: (Boolean) -> Unit,
    onTabletAutoDualChange: (Boolean) -> Unit,
    onToolbarActionsChange: (List<ToolbarAction>) -> Unit,
    onPdfReaderChange: (PdfReaderChoice) -> Unit,
    onRebuildIndex: () -> Unit,
    onOpenTree: () -> Unit,
    onOpenRemotes: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (only == null || only == SettingsTab.APPEARANCE) {
            SettingsSectionTitle(SettingsTab.APPEARANCE.label)
            AppearanceSection(
                values = values,
                systemDark = systemDark,
                onModeChange = onModeChange,
                onAccentChange = onAccentChange,
                onUiScaleChange = onUiScaleChange,
                onListDensityChange = onListDensityChange,
                onPickWallpaper = onPickWallpaper,
                onRemoveWallpaper = onRemoveWallpaper,
                onWallpaperScrimChange = onWallpaperScrimChange,
            )
        }
        if (only == null || only == SettingsTab.BROWSING) {
            SettingsSectionTitle(SettingsTab.BROWSING.label)
            BrowsingSection(
                values = values,
                onDefaultViewChange = onDefaultViewChange,
                onShowHiddenChange = onShowHiddenChange,
                onShowThumbnailsChange = onShowThumbnailsChange,
                onTabletAutoDualChange = onTabletAutoDualChange,
                onToolbarActionsChange = onToolbarActionsChange,
            )
        }
        if (only == null || only == SettingsTab.TOOLS) {
            SettingsSectionTitle(SettingsTab.TOOLS.label)
            ToolsSection(
                values = values,
                onPdfReaderChange = onPdfReaderChange,
                onRebuildIndex = onRebuildIndex,
                onOpenTree = onOpenTree,
                onOpenRemotes = onOpenRemotes,
            )
        }
        if (only == null || only == SettingsTab.ABOUT) {
            SettingsSectionTitle(SettingsTab.ABOUT.label)
            AboutSection(values = values, onOpenAbout = onOpenAbout)
        }
        Spacer(Modifier.heightIn(min = 8.dp))
    }
}
