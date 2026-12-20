package com.arke.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arke.android.core.Entry
import com.arke.android.ui.browser.BrowserScreen
import com.arke.android.ui.browser.BrowserViewModel
import com.arke.android.ui.preview.PreviewScreen
import com.arke.android.ui.theme.ArkeTheme
import com.arke.android.ui.trash.TrashScreen

/**
 * 毛坯期的根界面：文件列表 ⇄ 预览页，以及从列表菜单进入的回收站。
 * 等有了真正的导航与多窗口，再拆成 navigation 图；现在用几个状态的切换保持骨架简单。
 */
@Composable
fun ArkeApp(viewModel: BrowserViewModel = viewModel()) {
    ArkeTheme {
        var previewEntry by remember { mutableStateOf<Entry?>(null) }
        var showTrash by remember { mutableStateOf(false) }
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
                )
            }
        }
    }
}
