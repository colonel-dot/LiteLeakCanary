package com.example.liteleakcanary.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.liteleakcanary.R
import com.example.liteleakcanary.model.LeakInfo

object LeakNotifier {

    private const val CHANNEL_ID = "leak_canary_channel"
    private const val NOTIFICATION_ID = 1001

    fun notify(context: Context, leakInfo: LeakInfo) {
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
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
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
                description = "显示检测到的内存泄漏信息"
            }

            notificationManager.createNotificationChannel(channel)
        }
    }
}