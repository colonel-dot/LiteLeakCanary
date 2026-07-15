package com.example.liteleakcanary.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakInfo

private const val TAG = "LeakNotifier"

object LeakNotifier {

    private const val CHANNEL_ID = "leak_canary_channel"
    private const val NOTIFICATION_ID = 1001

    // 权限未授予时暂存的通知
    private val pendingLeakInfos = mutableListOf<LeakInfo>()
    private var permissionRequested = false

    fun notify(context: Context, leakInfo: LeakInfo) {
        Log.d(TAG, "notify: 马上要发内存泄露的通知了")

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!granted) {
                Log.w(TAG, "通知权限未授予，暂存泄漏通知: ${leakInfo.className}")
                pendingLeakInfos.add(leakInfo)

                if (!permissionRequested) {
                    permissionRequested = true
                    val intent = Intent(context, PermissionActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(intent)
                }
                return
            }
        }

        // 权限已授予，先发送之前暂存的通知
        flushPendingNotifications(context)

        // 发送当前通知
        sendNotification(context, leakInfo)
    }

    /**
     * 发送所有暂存的通知（由 PermissionActivity 在权限通过后调用）
     */
    internal fun flushPendingNotifications(context: Context) {
        permissionRequested = false
        if (pendingLeakInfos.isEmpty()) return
        Log.d(TAG, "flushPending: 发送暂存的 ${pendingLeakInfos.size} 条泄漏通知")
        pendingLeakInfos.forEach { sendNotification(context, it) }
        pendingLeakInfos.clear()
    }

    private fun sendNotification(context: Context, leakInfo: LeakInfo) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel(context, notificationManager)

        val intent = Intent(context, LeakDetailActivity::class.java).apply {
            putExtra("leak_id", leakInfo.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("检测到内存泄漏")
            .setContentText("发现 ${leakInfo.leakType} 泄漏: ${leakInfo.className}")
            .setSmallIcon(R.drawable.ic_leak)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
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
}
