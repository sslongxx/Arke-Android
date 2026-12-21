package com.arke.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskNotifications
import com.arke.android.ui.ArkeApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 初始化任务中心：恢复上次被中断的任务记录、创建通知渠道
        TaskManager.get(applicationContext)
        handleTaskIntent(intent)
        enableEdgeToEdge()
        setContent { ArkeApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTaskIntent(intent)
    }

    /** 从任务通知点进来时，请求打开任务面板。 */
    private fun handleTaskIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(TaskNotifications.EXTRA_OPEN_TASKS, false) == true) {
            intent.removeExtra(TaskNotifications.EXTRA_OPEN_TASKS)
            TaskManager.get(applicationContext).requestOpenPanel()
        }
    }
}
