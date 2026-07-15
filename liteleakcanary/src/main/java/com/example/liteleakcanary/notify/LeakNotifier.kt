package com.example.liteleakcanary.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakInfo
import com.example.liteleakcanary.model.LeakType
import com.example.liteleakcanary.serialization.LeakStore

private const val TAG = "LeakNotifier"

object LeakNotifier {

    private const val CHANNEL_ID = "leak_canary_channel"
    private const val NOTIFICATION_ID = 1001
    private const val PREFS_NAME = "leak_notifier_prefs"
    private const val KEY_PENDING_NOTIFY = "pending_notify"

    fun notify(context: Context, leakInfo: LeakInfo) {
        notifyAll(context, listOf(leakInfo))
    }

    /**
     * 批量推送内存泄漏通知：
     * 1. 先将泄漏记录持久化到 LeakStore（确保数据不丢失）
     * 2. 检查通知权限：
     *    - 有权限：直接发送通知
     *    - 无权限：启动 PermissionActivity 请求授权，授权完成后回调 sendPendingNotification
     * 3. 通知标题/正文标注当前累计检测到的内存泄漏总数
     * 4. 点击跳转至泄漏历史列表页 LeakListActivity
     */
    fun notifyAll(context: Context, leakInfos: List<LeakInfo>) {
        if (leakInfos.isEmpty()) return
        Log.d(TAG, "notifyAll: 马上要发内存泄露的通知了，本批 ${leakInfos.size} 条")

        // 1. 先持久化数据（确保即使权限申请失败，数据也不会丢失）
        val totalCount = LeakStore.saveAll(context, leakInfos)

        // 2. 检查通知权限
        if (!hasNotificationPermission(context)) {
            Log.d(TAG, "notifyAll: 无通知权限，启动授权页面")
            // 无权限时启动授权页面，授权完成后会调用 sendPendingNotification
            val intent = Intent(context, PermissionActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            return
        }

        // 3. 有权限，直接发送通知
        sendNotification(context, totalCount, leakInfos)
    }

    /**
     * 权限授权完成后调用，发送待发送的通知
     */
    fun sendPendingNotification(context: Context) {
        Log.d(TAG, "sendPendingNotification: 权限已授权，发送待发送通知")
        val leaks = LeakStore.getAll(context)
        if (leaks.isEmpty()) {
            Log.d(TAG, "sendPendingNotification: 无泄漏记录")
            return
        }
        val totalCount = leaks.size
        val latestLeaks = leaks.sortedByDescending { it.timestamp }
        sendNotification(context, totalCount, latestLeaks)
    }

    private fun sendNotification(context: Context, totalCount: Int, leakInfos: List<LeakInfo>) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel(context, notificationManager)

        // 点击跳转至泄漏历史列表页
        val intent = Intent(context, LeakListActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val latest = leakInfos.first()

        val title = if (totalCount > 1) {
            "已检测到 $totalCount 处内存泄漏"
        } else {
            "检测到内存泄漏"
        }

        val contentText = buildString {
            append("最新: ")
            append(leakTypeLabel(latest.leakType))
            append(" - ")
            append(simpleClassName(latest.className))
        }

        val inboxStyle = NotificationCompat.InboxStyle()
            .setSummaryText("累计 $totalCount 处泄漏")
            .setBigContentTitle(title)

        LeakStore.getAll(context)
            .sortedByDescending { it.timestamp }
            .take(6)
            .forEach { leak ->
                inboxStyle.addLine(
                    "· ${leakTypeLabel(leak.leakType)} ${simpleClassName(leak.className)}"
                )
            }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_leak)
            .setContentIntent(pendingIntent)
            .setStyle(inboxStyle)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
        Log.d(TAG, "sendNotification: 通知已发送")
    }

    /**
     * 检查是否拥有通知权限
     * Android 13+ 需要 POST_NOTIFICATIONS 权限
     */
    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun createNotificationChannel(context: Context, notificationManager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "内存泄漏检测",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "检测到的内存泄漏"
            }

            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun leakTypeLabel(type: LeakType): String = when (type) {
        LeakType.ACTIVITY -> "Activity"
        LeakType.FRAGMENT -> "Fragment"
        LeakType.VIEW -> "View"
        LeakType.SERVICE -> "Service"
        LeakType.OTHER -> "对象"
    }

    private fun simpleClassName(className: String): String =
        className.substringAfterLast('.')
}