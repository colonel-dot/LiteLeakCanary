package com.example.liteleakcanary.watcher

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.example.liteleakcanary.config.LeakConfig
import com.example.liteleakcanary.model.WatchedReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.UUID

class RefWatcher(
    private val config: LeakConfig
): Application.ActivityLifecycleCallbacks, FragmentManager.FragmentLifecycleCallbacks()
{

    private val referenceQueue = ReferenceQueue<Any>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)



    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (config.enableActivityDetection) {
            watchActivity(activity)
            if (activity is FragmentActivity) {
                activity.supportFragmentManager.registerFragmentLifecycleCallbacks(this, true)
            }
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        TODO("Not yet implemented")
    }


    override fun onFragmentAttached(fm: FragmentManager, f: Fragment, context: Context) {
        super.onFragmentAttached(fm, f, context)
    }

    override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
        super.onFragmentDestroyed(fm, f)
    }

    private fun watchActivity(activity: Activity) {
        val key = "activity_${activity.javaClass.name}_${UUID.randomUUID()}"
        val weakReference = WatchedReference(
            key = key,
            weakReference = WeakReference(activity, referenceQueue),
            className = activity.javaClass.name,
            timestamp = System.currentTimeMillis()
        )
    }

    override fun onActivityStarted(p0: Activity) {    }
    override fun onActivityResumed(p0: Activity) {    }
    override fun onActivityPaused(p0: Activity) {    }
    override fun onActivityStopped(p0: Activity) {    }
    override fun onActivitySaveInstanceState(p0: Activity, p1: Bundle) {    }
}