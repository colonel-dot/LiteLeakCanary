package com.example.debug

import android.content.Intent
import android.os.IBinder
import android.util.Log

class LeakyService : com.example.liteleakcanary.service.LeakyService() {

    companion object {

        private var leakedService: LeakyService? = null

        // 静态列表持有Service实例，导致Service泄漏
        private val leakedServices = mutableListOf<LeakyService>()


        fun getLeakedService(): LeakyService? = leakedService

        fun addLeakedService(service: LeakyService) {
            leakedServices.add(service)
            Log.d("LeakyService", "Service添加到静态列表，可能导致Service泄漏")
        }

        fun clearLeaks() {
            leakedService = null
            leakedServices.clear()
            Log.d("LeakyService", "已清除静态泄漏引用")
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.d("LeakyService", "Service创建")
        // 保存Service实例到静态字段，导致Service无法被回收
        leakedService = this
        // 同时添加到静态列表
        addLeakedService(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("LeakyService", "Service启动")

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d("LeakyService", "Service销毁")
    }
}