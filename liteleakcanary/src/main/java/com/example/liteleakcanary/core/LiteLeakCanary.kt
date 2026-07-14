package com.example.liteleakcanary.core

import android.app.Application
import android.content.Context
import android.util.Log
import com.example.liteleakcanary.config.LeakConfig

private const val TAG = "LiteLeakCanary"

class LiteLeakCanary {

    companion object{
        lateinit var refWatcher : RefWatcher
        private var serviceWatcher: ServiceWatcher? = null

        fun install(application: Application, config: LeakConfig = LeakConfig.default(application)) {
            refWatcher = RefWatcher(config)
            application.registerActivityLifecycleCallbacks(refWatcher)

            // 初始化 Service 内存泄漏监控
            if (config.enableServiceDetection) {
                serviceWatcher = ServiceWatcher(config, refWatcher)
                val success = serviceWatcher!!.initialize()
                if (success) {
                    Log.d(TAG, "Service leak detection started successfully")
                } else {
                    Log.w(TAG, "Service leak detection failed to start")
                }
            }
        }

         fun watch(obj: Any) {
             Log.d(TAG, "watch: LiteCanary类中调用了watch方法")
            refWatcher.watch(obj)
        }

        fun scheduleLeakCheck() {
            refWatcher.scheduleLeakCheck()
        }

        fun stopServiceWatcher() {
            serviceWatcher?.stop()
        }
    }
}