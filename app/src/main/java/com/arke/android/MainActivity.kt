package com.arke.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.arke.android.core.intent.SystemIntake
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskNotifications
import com.arke.android.ui.ArkeApp
import com.arke.android.ui.browser.BrowserViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 初始化任务中心：恢复上次被中断的任务记录、创建通知渠道
        TaskManager.get(applicationContext)
        handleIntent(intent)
        enableEdgeToEdge()
        setContent { ArkeApp(viewModel = viewModel) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * 处理从通知、桌面快捷方式、外部分享或「打开方式」进入的 Intent。
     * 处理完把 action/data 清掉，避免 Activity 重建时同一个 Intent 被重复消费。
     */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        handleTaskIntent(intent)
        val request = SystemIntake.parse(intent) ?: return
        intent.action = null
        intent.data = null
        viewModel.handleSystemRequest(request)
    }

    /** 从任务通知点进来时，请求打开任务面板。 */
    private fun handleTaskIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(TaskNotifications.EXTRA_OPEN_TASKS, false) == true) {
            intent.removeExtra(TaskNotifications.EXTRA_OPEN_TASKS)
            TaskManager.get(applicationContext).requestOpenPanel()
        }
    }
}
