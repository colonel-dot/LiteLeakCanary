package com.example.liteleakcanary.core

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.example.liteleakcanary.config.LeakConfig
import com.example.liteleakcanary.model.WatchedWeakReference
import kotlinx.coroutines.*
import java.lang.ref.ReferenceQueue
import java.util.*
import java.util.concurrent.ConcurrentHashMap


private const val TAG = "RefWatcher"

class RefWatcher(private val config: LeakConfig) :
    Application.ActivityLifecycleCallbacks,
    FragmentManager.FragmentLifecycleCallbacks() {

    private val referenceQueue = ReferenceQueue<Any>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // 所有正在被观察的引用
    private val watchedReferences = ConcurrentHashMap<String, WatchedWeakReference>()

    private var isAppInBack: Boolean = false
    private var lastGcTime: Long = 0L

    @Volatile
    private var isCheckingScheduled = false

    private var startedActivityCount = 0


    /**
     * 开始监控一个对象
     */
    fun watch(obj: Any, tag: String = "") {
        val key = UUID.randomUUID().toString()
        val className = obj.javaClass.name

        val reference = WatchedWeakReference(
            key = key,
            referent = obj,
            className = className,
            timestamp = System.currentTimeMillis(),
            queue = referenceQueue
        )

        watchedReferences[key] = reference
        println("开始监控: $className (key: $key)")
    }

    private fun scheduleLeakCheck() {
        if (isCheckingScheduled) return
        isCheckingScheduled = true

        scope.launch {
            delay(config.watchDelayMillis)
            performLeakCheck()
            isCheckingScheduled = false
        }
    }

    private fun performLeakCheck() {
        // 第一次清理，同步 ReferenceQueue，移除已经被回收的对象
        removeWeaklyReachableObjects()

        // 检查是否需要触发强制 GC
        if (shouldTriggerGc()) {
            triggerGc()
            // 第二次清理，GC 后再次同步队列
            removeWeaklyReachableObjects()
        }

        // 此时还留在 watchedReferences 里的，且超过一定时间的，判定为疑似泄漏
        checkLeaks()
    }

    private fun removeWeaklyReachableObjects() {
        Log.d(TAG, "removeWeaklyReachableObjects: 移除回收对象")
        var ref = referenceQueue.poll()
        while (ref != null) {
            if (ref is WatchedWeakReference) {
                // 如果能从队列里 poll 出来，说明对象已正常回收
                watchedReferences.remove(ref.key)
            }
            ref = referenceQueue.poll()
        }
    }

    private fun checkLeaks() {
        val now = System.currentTimeMillis()
        watchedReferences.values.forEach { ref ->
            // 如果对象在被 watch 后，经过 delay 和 GC 依然没被回收 ，且存活时间超过阈值，则上报
            if (now - ref.timestamp >= config.watchDelayMillis) {
                // 这里还可以进一步调用 ref.get()，如果返回 null 说明刚被回收还没进队列
                if (ref.get() != null) {

                }
            }
        }
    }

    private fun shouldTriggerGc(): Boolean {
        if (watchedReferences.isEmpty()) return false
        if (isAppInBack) return true

        val now = System.currentTimeMillis()
        return watchedReferences.size >= config.retainedVisibleThreshold &&
                (now - lastGcTime > config.GC_THROTTLE_MS)
    }


    private fun triggerGc() {
        repeat(2) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            Thread.sleep(100)
        }
        Log.d(TAG, "triggerGc: 强制触发了GC")
        lastGcTime = System.currentTimeMillis()
    }


    override fun onActivityDestroyed(activity: Activity) {
        if (config.enableActivityDetection) {
            watch(activity)
        }
        scheduleLeakCheck()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (config.enableActivityDetection) {
            if (activity is FragmentActivity) {
                activity.supportFragmentManager.registerFragmentLifecycleCallbacks(this, true)
            }
        }
    }

    override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
        watch(f)
        scheduleLeakCheck()
    }

    override fun onActivityStarted(p0: Activity) {
        startedActivityCount++
        isAppInBack = false
    }

    override fun onActivityStopped(p0: Activity) {
        startedActivityCount--
        if (startedActivityCount == 0) {
            isAppInBack = true
            scheduleLeakCheck()
        }
    }

    override fun onActivityResumed(p0: Activity) {}
    override fun onActivityPaused(p0: Activity) {}
    override fun onActivitySaveInstanceState(p0: Activity, p1: Bundle) {}
}