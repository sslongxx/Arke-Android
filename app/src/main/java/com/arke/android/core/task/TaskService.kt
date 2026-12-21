package com.arke.android.core.task

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.ServiceCompat

/**
 * 前台任务服务：只负责把进程提升为前台并展示进行中通知，真正的任务队列在 [TaskManager]。
 * 声明为 dataSync 类型，Android 15+ 超时时通过 [onTimeout] 取消任务并退出。
 */
class TaskService : Service() {
    override fun onCreate() {
        super.onCreate()
        TaskNotifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = TaskManager.get(this)
        val notification = manager.activeNotificationForService()
        runCatching {
            ServiceCompat.startForeground(
                this,
                TaskNotifications.ACTIVE_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        }
        if (!manager.hasActive()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun onTimeout(startId: Int, fgsType: Int) {
        TaskManager.get(this).onServiceTimeout()
        stopSelf()
    }

    override fun onDestroy() {
        TaskManager.get(this).onServiceDestroyed()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** 通知栏「取消」按钮的接收器。 */
class TaskActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CANCEL_TASK) {
            val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
            if (taskId > 0) TaskManager.get(context).cancel(taskId)
        }
    }

    companion object {
        const val ACTION_CANCEL_TASK = "com.arke.android.action.CANCEL_TASK"
        const val EXTRA_TASK_ID = "task_id"
    }
}
