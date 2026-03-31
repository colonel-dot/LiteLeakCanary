package com.example.liteleakcanary.core

import android.app.Application
import android.content.Context
import android.util.Log
import com.example.liteleakcanary.config.LeakConfig

private const val TAG = "LiteLeakCanary"

class LiteLeakCanary {

    companion object{
        lateinit var refWatcher : RefWatcher

        fun install(application: Application, config: LeakConfig = LeakConfig.default(application)) {
            refWatcher = RefWatcher(config)
            application.registerActivityLifecycleCallbacks(refWatcher)
        }

         fun watch(obj: Any) {
             Log.d(TAG, "watch: LiteCanary类中调用了watch方法")
            refWatcher.watch(obj)
        }

        fun scheduleLeakCheck() {
            refWatcher.scheduleLeakCheck()
        }
    }
}