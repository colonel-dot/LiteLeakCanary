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
    private const val EXTRA_LEAK_ID = "leak_id"

    fun notify(context: Context, leakInfo: LeakInfo) {
        notifyAll(context, listOf(leakInfo))
    }

    /**
     * 批量推送内存泄漏通知：
     * 1. 将本批泄漏记录持久化到 LeakStore（跨批次累计）；
     * 2. 通知标题/正文标注当前累计检测到的内存泄漏总数；
     * 3. 使用 InboxStyle 展示最近若干条泄漏，提升可读性；
     * 4. 点击跳转至最新一条泄漏的详情页。
     */
    fun notifyAll(context: Context, leakInfos: List<LeakInfo>) {
        if (leakInfos.isEmpty()) return
        Log.d(TAG, "notifyAll: 马上要发内存泄露的通知了，本批 ${leakInfos.size} 条")

        ensureNotificationPermission(context)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel(context, notificationManager)

        // 持久化 + 获取累计总数
        val totalCount = LeakStore.saveAll(context, leakInfos)

        // 选取最新一条（按时间戳最大）作为点击跳转目标
        val latest = leakInfos.maxByOrNull { it.timestamp } ?: leakInfos.last()

        val intent = Intent(context, LeakDetailActivity::class.java).apply {
            putExtra(EXTRA_LEAK_ID, latest.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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
            .setSummaryText("累计 $totalCount 处泄漏 · 本批新增 ${leakInfos.size} 处")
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
    }

    private fun ensureNotificationPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = context.checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!granted) {
                val intent = Intent(context, PermissionActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
            }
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
