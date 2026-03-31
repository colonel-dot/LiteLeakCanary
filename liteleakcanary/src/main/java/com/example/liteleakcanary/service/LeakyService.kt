package com.example.liteleakcanary.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.example.liteleakcanary.core.LiteLeakCanary

private const val TAG = "LeakyService"

open class LeakyService: Service() {

    override fun onBind(intent: Intent?): IBinder? {
        TODO("Not yet implemented")
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy: 监听到一个服务的销毁了")
        LiteLeakCanary.watch(this)
        LiteLeakCanary.scheduleLeakCheck()
    }
}