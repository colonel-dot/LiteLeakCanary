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
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakInfo

private const val TAG = "LeakNotifier"

object LeakNotifier {

    private const val CHANNEL_ID = "leak_canary_channel"
    private const val NOTIFICATION_ID = 1001

    fun notify(context: Context, leakInfo: LeakInfo) {
        Log.d(TAG, "notify: 马上要发内存泄露的通知了")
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

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel(context, notificationManager)

        val intent = Intent(context, LeakDetailActivity::class.java).apply {
            putExtra("leak_id", leakInfo.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            //非Activity环境启动  or  目标Activity存在则复用，清空上面的页面
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
            //如果之前有PendingIntent就取消旧的。 or PendingIntent不可篡改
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