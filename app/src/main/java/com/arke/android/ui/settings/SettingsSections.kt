package com.arke.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arke.android.R
import com.arke.android.core.prefs.ListDensity
import com.arke.android.core.prefs.PdfReaderChoice
import com.arke.android.core.prefs.ToolbarAction
import com.arke.android.core.prefs.UiScale
import com.arke.android.core.prefs.ViewMode
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeAccent
import com.arke.android.ui.theme.ArkeCard
import com.arke.android.ui.theme.ArkeCardHeading
import com.arke.android.ui.theme.ArkeHairline
import com.arke.android.ui.theme.ArkeSecondaryButton
import com.arke.android.ui.theme.ArkeSegmented
import com.arke.android.ui.theme.ArkeSettingRow
import com.arke.android.ui.theme.ArkeSwitch
import com.arke.android.ui.theme.ThemeMode
import com.arke.android.ui.theme.buildArkeColors

/** 设置页展示的全部取值；由根界面从偏好与会话状态里读出。 */
data class SettingsValues(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val accentId: String = ArkeAccent.default.id,
    val uiScale: UiScale = UiScale.STANDARD,
    val listDensity: ListDensity = ListDensity.STANDARD,
    val defaultView: ViewMode = ViewMode.LIST,
    val showHidden: Boolean = false,
    val showThumbnails: Boolean = true,
    val tabletAutoDual: Boolean = false,
    val toolbarActions: List<ToolbarAction> = ToolbarAction.defaultList,
    val isTablet: Boolean = false,
    val pdfReader: PdfReaderChoice = PdfReaderChoice.QINGYUE,
    val indexScanning: Boolean = false,
    val indexStatus: String = "",
    val remoteCount: Int = 0,
    val versionName: String = "0.16.1",
)

@Composable
internal fun SettingsSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        color = Arke.colors.ink,
        modifier = modifier.padding(bottom = 2.dp),
    )
}

/** 外观：主题模式、强调色、界面字号与列表密度。 */
@Composable
internal fun AppearanceSection(
    values: SettingsValues,
    systemDark: Boolean,
    onModeChange: (ThemeMode) -> Unit,
    onAccentChange: (String) -> Unit,
    onUiScaleChange: (UiScale) -> Unit,
    onListDensityChange: (ListDensity) -> Unit,
) {
    val c = Arke.colors
    val accent = ArkeAccent.byId(values.accentId)
    val dark = when (values.mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    ArkeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ArkeCardHeading("主题模式")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ThemeMode.entries.forEach { option ->
                    val selected = option == values.mode
                    val previewDark = when (option) {
                        ThemeMode.SYSTEM -> systemDark
                        ThemeMode.LIGHT -> false
                        ThemeMode.DARK -> true
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onModeChange(option) },
                            )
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    row.forEach { item ->
                        val selected = item.id == values.accentId
                        val swatch = Color(if (dark) item.dark else item.swatch)
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onAccentChange(item.id) },
                                )
                                .semantics { contentDescription = item.label }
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
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
            Text(
                text = "选中行、进度条与主要按钮会换用强调色；文字对比度按浅 / 深色分别校正。",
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
            ArkeCardHeading("界面字号 · ${values.uiScale.percent}%")
            ArkeSegmented(
                options = UiScale.entries,
                selected = values.uiScale,
                onSelect = onUiScaleChange,
                label = { it.label },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.wash)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("示例", style = MaterialTheme.typography.labelSmall, color = c.muted)
                Text(
                    text = "2026 旅行照片",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.ink,
                )
                Text(
                    text = "2.4 MB · 2026年12月20日",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            }
            Text(
                text = "相对系统字体大小缩放（小 85% · 标准 100% · 大 115% · 特大 130%）；只改文字，图标与间距保持不变。",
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
            ArkeCardHeading("列表密度 · ${values.listDensity.label}")
            ArkeSegmented(
                options = ListDensity.entries,
                selected = values.listDensity,
                onSelect = onListDensityChange,
                label = { it.label },
            )
            Text(
                text = "调整列表的行高、图标大小与网格列宽；紧凑更密，舒适留白更多。",
                style = MaterialTheme.typography.bodySmall,
                color = c.subtle,
            )
        }
    }
}

/** 浏览：默认视图、隐藏文件、缩略图与平板双栏。 */
@Composable
internal fun BrowsingSection(
    values: SettingsValues,
    onDefaultViewChange: (ViewMode) -> Unit,
    onShowHiddenChange: (Boolean) -> Unit,
    onShowThumbnailsChange: (Boolean) -> Unit,
    onTabletAutoDualChange: (Boolean) -> Unit,
    onToolbarActionsChange: (List<ToolbarAction>) -> Unit,
) {
    val c = Arke.colors
    ArkeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ArkeCardHeading("默认视图")
            ArkeSegmented(
                options = ViewMode.entries,
                selected = values.defaultView,
                onSelect = onDefaultViewChange,
                label = { it.label },
            )
            Text(
                text = "没有单独记住视图的文件夹沿用默认视图；在文件夹的「更多」菜单里切换视图只影响那个文件夹。",
                style = MaterialTheme.typography.bodySmall,
                color = c.subtle,
            )
            ArkeHairline(modifier = Modifier.padding(vertical = 2.dp))
            ArkeSettingRow(
                title = "显示隐藏文件",
                description = "显示以「.」开头的文件与文件夹",
                trailing = {
                    ArkeSwitch(
                        checked = values.showHidden,
                        onCheckedChange = onShowHiddenChange,
                        contentDescription = "显示隐藏文件",
                    )
                },
            )
            ArkeSettingRow(
                title = "显示缩略图",
                description = "为图片、视频、PDF 与文件夹生成缩略图；关闭可省去解码开销",
                trailing = {
                    ArkeSwitch(
                        checked = values.showThumbnails,
                        onCheckedChange = onShowThumbnailsChange,
                        contentDescription = "显示缩略图",
                    )
                },
            )
        }
    }

    if (values.isTablet) {
        ArkeCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ArkeCardHeading("平板布局")
                ArkeSettingRow(
                    title = "平板默认双栏",
                    description = "开启后平板启动时进入双栏；手动切换后会被会话记住，不会反复打开。",
                    trailing = {
                        ArkeSwitch(
                            checked = values.tabletAutoDual,
                            onCheckedChange = onTabletAutoDualChange,
                            contentDescription = "平板默认双栏",
                        )
                    },
                )
                Text(
                    text = "双栏在宽屏下左右并排，手机竖屏上下分栏；宽屏下设置页也会改为左侧导航、右侧内容。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.subtle,
                )
            }
        }
    }

    ToolbarSettingsCard(
        selected = values.toolbarActions,
        onChange = onToolbarActionsChange,
    )
}

/** 顶栏工具栏自定义：像原版 Arke 的布局编辑器那样隐藏不用的按钮，但手机端以勾选代替拖拽。 */
@Composable
private fun ToolbarSettingsCard(
    selected: List<ToolbarAction>,
    onChange: (List<ToolbarAction>) -> Unit,
) {
    val c = Arke.colors
    ArkeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ArkeCardHeading("顶栏工具栏 · 已选 ${selected.size}/${ToolbarAction.MAX_VISIBLE}")
            Text(
                text = "选择显示在顶栏右侧的按钮，最多 ${ToolbarAction.MAX_VISIBLE} 个。未勾选的功能仍可在「更多」菜单里使用，「更多」始终保留。",
                style = MaterialTheme.typography.bodySmall,
                color = c.subtle,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolbarAction.entries.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        row.forEach { action ->
                            val on = action in selected
                            val canToggle = on || selected.size < ToolbarAction.MAX_VISIBLE
                            val shape = RoundedCornerShape(8.dp)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(if (on) c.signalWash else Color.Transparent)
                                    .border(1.dp, if (on) c.signal else c.line, shape)
                                    .toggleable(
                                        value = on,
                                        enabled = canToggle,
                                        role = Role.Checkbox,
                                        onValueChange = {
                                            onChange(if (on) selected - action else selected + action)
                                        },
                                    )
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (on) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_arke_check),
                                        contentDescription = null,
                                        tint = c.signal,
                                        modifier = Modifier.size(14.dp),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .border(1.dp, c.lineStrong, RoundedCornerShape(3.dp)),
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (canToggle) c.ink else c.disabled,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 工具：PDF 阅读器、全盘索引、授权文件夹与网络位置。 */
@Composable
internal fun ToolsSection(
    values: SettingsValues,
    onPdfReaderChange: (PdfReaderChoice) -> Unit,
    onRebuildIndex: () -> Unit,
    onOpenTree: () -> Unit,
    onOpenRemotes: () -> Unit,
) {
    val c = Arke.colors
    ArkeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ArkeCardHeading("PDF 阅读器")
            ArkeSegmented(
                options = PdfReaderChoice.entries,
                selected = values.pdfReader,
                onSelect = onPdfReaderChange,
                label = { it.label },
            )
            Text(
                text = values.pdfReader.description + "。选择后，下次打开 PDF 时生效。",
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
            ArkeCardHeading("全盘索引")
            ArkeSettingRow(
                title = if (values.indexScanning) "正在建立索引…" else "全盘搜索索引",
                description = values.indexStatus.ifEmpty { "索引准备中…" },
                trailing = {
                    ArkeSecondaryButton(
                        text = "重建",
                        onClick = onRebuildIndex,
                        enabled = !values.indexScanning,
                    )
                },
            )
            Text(
                text = "索引由系统后台定期维护；新建或移动大量文件后可手动重建，重建期间旧索引仍可搜索。",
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
            ArkeCardHeading("存储与网络")
            ArkeSettingRow(
                title = "授权文件夹",
                description = "通过系统文件选择器授权一个 SAF 目录，只在授权范围内读写",
                trailing = { ArkeSecondaryButton(text = "选择…", onClick = onOpenTree) },
            )
            ArkeHairline()
            ArkeSettingRow(
                title = "网络位置",
                description = if (values.remoteCount > 0) {
                    "已保存 ${values.remoteCount} 个连接（SFTP / WebDAV / FTP）"
                } else {
                    "SFTP / WebDAV / FTP，连接与密码只保存在本机"
                },
                trailing = { ArkeSecondaryButton(text = "管理…", onClick = onOpenRemotes) },
            )
        }
    }
}

/** 关于：版本、更新说明与开源许可。 */
@Composable
internal fun AboutSection(
    values: SettingsValues,
    onOpenAbout: () -> Unit,
) {
    val c = Arke.colors
    ArkeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ArkeCardHeading("版本")
            Text(
                text = "Arke Android ${values.versionName}",
                style = MaterialTheme.typography.bodyLarge,
                color = c.ink,
            )
            Text(
                text = "Unofficial Android port of Arke. 配色、字体规则、文件图标与界面图标来自 Koimsurai/Arke（AGPL-3.0）；" +
                    "轻阅版 PDF 阅读器来自 sslongxx/qingyue（MIT）。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            Spacer(Modifier.height(2.dp))
            Row {
                ArkeSecondaryButton(text = "更新说明", onClick = onOpenAbout)
            }
        }
    }

    ArkeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ArkeCardHeading("开源许可")
            Text(
                text = "本应用以 AGPL-3.0-only 发布；上游 Arke 内核与素材保留原许可。详见仓库的 LICENSE、NOTICE 与 THIRD_PARTY_NOTICES.md。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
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
