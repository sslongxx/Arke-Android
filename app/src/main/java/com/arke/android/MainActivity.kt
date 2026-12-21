package com.arke.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.arke.android.core.index.IndexWork
import com.arke.android.core.intent.SystemIntake
import com.arke.android.core.remote.RemoteSession
import com.arke.android.core.task.TaskManager
import com.arke.android.core.task.TaskNotifications
import com.arke.android.ui.ArkeApp
import com.arke.android.ui.browser.BrowserViewModel
import com.arke.android.ui.browser.handleSystemRequest
import com.arke.android.ui.browser.refreshPermission
import com.arke.android.ui.browser.saveSession

class MainActivity : ComponentActivity() {
    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 初始化网络位置模块：known_hosts 与下载缓存都放在应用私有目录（不访问网络）
        RemoteSession.init(applicationContext)
        // 初始化任务中心：恢复上次被中断的任务记录、创建通知渠道
        TaskManager.get(applicationContext)
        // 注册定期后台索引维护（WorkManager）
        IndexWork.schedule(applicationContext)
        handleIntent(intent)
        enableEdgeToEdge()
        setContent { ArkeApp(viewModel = viewModel) }
    }

    override fun onResume() {
        super.onResume()
        // 回到前台时检查「所有文件访问」权限是否被系统回收或重新授予（任何页面都能感知）
        viewModel.refreshPermission()
    }

    override fun onStop() {
        super.onStop()
        // 进程可能在后台被回收：离开界面前把标签页 / 路径 / 选中状态落盘
        viewModel.saveSession()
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
