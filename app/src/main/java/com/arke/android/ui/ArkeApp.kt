package com.arke.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arke.android.core.AppSettings
import com.arke.android.core.Entry
import com.arke.android.ui.browser.BrowserScreen
import com.arke.android.ui.browser.BrowserViewModel
import com.arke.android.ui.preview.PreviewScreen
import com.arke.android.ui.settings.SettingsScreen
import com.arke.android.ui.theme.Arke
import com.arke.android.ui.theme.ArkeAccent
import com.arke.android.ui.theme.ArkeTheme
import com.arke.android.ui.theme.ThemeMode
import com.arke.android.ui.trash.TrashScreen

/**
 * 根界面：文件列表 ⇄ 预览页、回收站与设置页。
 * 主题模式与强调色在这里持有，改动后立即作用于整棵树并写入设置。
 */
@Composable
fun ArkeApp(viewModel: BrowserViewModel = viewModel()) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    var mode by remember {
        mutableStateOf(
            ThemeMode.entries.firstOrNull { it.name == settings.themeMode } ?: ThemeMode.SYSTEM,
        )
    }
    var accentId by remember { mutableStateOf(ArkeAccent.byId(settings.accent).id) }
    var previewEntry by remember { mutableStateOf<Entry?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    ArkeTheme(mode = mode, accentId = accentId) {
        val c = Arke.colors
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.ground),
        ) {
            val entry = previewEntry
            when {
                entry != null -> {
                    BackHandler { previewEntry = null }
                    PreviewScreen(
                        entry = entry,
                        onClose = {
                            previewEntry = null
                            viewModel.refreshActiveTab()
                        },
                    )
                }

                showSettings -> {
                    SettingsScreen(
                        mode = mode,
                        accentId = accentId,
                        onModeChange = { next ->
                            mode = next
                            settings.themeMode = next.name
                        },
                        onAccentChange = { id ->
                            accentId = id
                            settings.accent = id
                        },
                        onClose = { showSettings = false },
                    )
                }

                showTrash -> {
                    TrashScreen(onClose = {
                        showTrash = false
                        viewModel.refreshActiveTab()
                    })
                }

                else -> {
                    BrowserScreen(
                        viewModel = viewModel,
                        onPreview = { previewEntry = it },
                        onOpenTrash = { showTrash = true },
                        onOpenSettings = { showSettings = true },
                    )
                }
            }
        }
    }
}
