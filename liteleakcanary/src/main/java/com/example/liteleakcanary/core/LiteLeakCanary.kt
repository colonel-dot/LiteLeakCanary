package com.example.liteleakcanary.core

import android.app.Application
import android.content.Context
import com.example.liteleakcanary.config.LeakConfig

class LiteLeakCanary {

    companion object{
        lateinit var refWatcher : RefWatcher
        private fun installWatcher(application: Application, config: LeakConfig = LeakConfig.default(application)) {
            refWatcher = RefWatcher(config)
            application.registerActivityLifecycleCallbacks(refWatcher)
        }


    }

}