package com.arke.android.core.task

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.arke.android.MainActivity
import com.arke.android.R

/** 任务中心的三个通知渠道，以及进行中 / 结果 / 等待确认三种通知。 */
object TaskNotifications {
    const val CHANNEL_ACTIVE = "arke_tasks_active"
    const val CHANNEL_DONE = "arke_tasks_done"
    const val CHANNEL_CONFLICT = "arke_tasks_conflict"

    const val ACTIVE_NOTIF_ID = 4101
    const val DONE_NOTIF_ID = 4102
    const val CONFLICT_NOTIF_ID = 4103

    const val EXTRA_OPEN_TASKS = "com.arke.android.extra.OPEN_TASKS"

    fun createChannels(context: Context) {
        val nm = NotificationManagerCompat.from(context)
        val active = NotificationChannel(
            CHANNEL_ACTIVE,
            "进行中的任务",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "复制、移动、压缩、解压等后台任务的进度"
            setShowBadge(false)
        }
        val done = NotificationChannel(
            CHANNEL_DONE,
            "任务结果",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "任务完成、失败或被取消时的提醒"
        }
        val conflict = NotificationChannel(
            CHANNEL_CONFLICT,
            "任务需要确认",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "目标位置存在同名项目，等待你选择如何处理"
        }
        nm.createNotificationChannel(active)
        nm.createNotificationChannel(done)
        nm.createNotificationChannel(conflict)
    }

    private fun contentIntent(context: Context, openTasks: Boolean, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openTasks) putExtra(EXTRA_OPEN_TASKS, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelAction(context: Context, taskId: Long, requestCode: Int): PendingIntent {
        val intent = Intent(context, TaskActionReceiver::class.java).apply {
            action = TaskActionReceiver.ACTION_CANCEL_TASK
            putExtra(TaskActionReceiver.EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 进行中的任务通知：标题是任务名，正文是阶段/字节进度，带「取消」按钮。 */
    fun buildActive(context: Context, task: FileTask, queued: Int): Notification {
        val waiting = task.status == TaskStatus.WAITING_CONFLICT
        val text = when {
            task.detail != null -> task.detail
            waiting -> "等待你确认同名项目如何处理"
            task.status == TaskStatus.QUEUED -> "排队中…"
            else -> "准备中…"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_arke)
            .setContentTitle(task.title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent(context, openTasks = !waiting, requestCode = 1))
            .setSubText(if (queued > 0) "另有 $queued 项排队" else null)
            .addAction(
                0,
                "取消",
                cancelAction(context, task.id, requestCode = task.id.toInt()),
            )
        val progress = task.progress
        if (progress != null && task.status == TaskStatus.RUNNING) {
            builder.setProgress(1000, (progress.coerceIn(0f, 1f) * 1000).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    /** 服务刚启动时任务可能已经结束，startForeground 仍需要一条通知。 */
    fun buildIdle(context: Context): Notification =
        NotificationCompat.Builder(context, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_arke)
            .setContentTitle("Arke 任务")
            .setContentText("准备中…")
            .setOngoing(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .setContentIntent(contentIntent(context, openTasks = true, requestCode = 1))
            .build()

    /** 任务结束通知：完成 / 失败 / 取消；点击打开任务列表。 */
    fun buildFinished(context: Context, task: FileTask, status: TaskStatus, message: String): Notification {
        val title = when (status) {
            TaskStatus.DONE -> "任务完成"
            TaskStatus.FAILED -> "任务失败"
            TaskStatus.CANCELLED -> "任务已取消"
            else -> "任务结束"
        }
        return NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_arke)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${task.title}：$message"))
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context, openTasks = true, requestCode = 2))
            .build()
    }

    /** 等待冲突确认的高优先级通知；回答后由 TaskManager 取消。 */
    fun buildConflict(context: Context, task: FileTask, conflict: TaskConflict): Notification {
        val text = "「${conflict.entryName}」已存在（第 ${conflict.index}/${conflict.total} 项）。" +
            "点按选择保留两者、覆盖或跳过。"
        return NotificationCompat.Builder(context, CHANNEL_CONFLICT)
            .setSmallIcon(R.drawable.ic_stat_arke)
            .setContentTitle("需要确认：目标已有同名项目")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(contentIntent(context, openTasks = false, requestCode = 3))
            .addAction(
                0,
                "取消任务",
                cancelAction(context, task.id, requestCode = 7000 + (task.id % 1000).toInt()),
            )
            .build()
    }
}
