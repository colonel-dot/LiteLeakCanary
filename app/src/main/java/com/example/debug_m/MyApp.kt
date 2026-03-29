package com.example.debug_m

import android.app.Application
import com.example.liteleakcanary.core.LiteLeakCanary

class MyApp: Application() {
    override fun onCreate() {
        super.onCreate()
        // 初始化LeakCanary
        LiteLeakCanary.install(this)
    }
}