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
import kotlinx.coroutines.launch
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

private const val retainedVisibleThreshold = 5
private const val GC_THROTTLE_MS = 5_000L


class RefWatcher(
    private val config: LeakConfig
): Application.ActivityLifecycleCallbacks, FragmentManager.FragmentLifecycleCallbacks()
{

    private val referenceQueue = ReferenceQueue<Any>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val watchedReferences = ConcurrentHashMap<String, WatchedReference>()
    private val objectToKey = IdentityHashMap<Any, String>()

    private var isAppInBack: Boolean = false
    private var lastGcTime: Long = 0L

    @Volatile
    private var isCheckingScheduled = false

    @Volatile
    private var startedActivityCount = 0

    private val retainedKeys = Collections.synchronizedSet(mutableSetOf<String>())

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (config.enableActivityDetection) {
            watch(activity)
            if (activity is FragmentActivity) {
                activity.supportFragmentManager.registerFragmentLifecycleCallbacks(this, true)
            }
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        scheduleLeakCheck()
    }


    override fun onFragmentAttached(fm: FragmentManager, f: Fragment, context: Context) {
        super.onFragmentAttached(fm, f, context)
        watch(f)
    }

    override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
        super.onFragmentDestroyed(fm, f)

    }


    private fun watch(obj: Any, tag: String = "") {
        if (objectToKey.contains(obj)) { return }
        val key = buildKey(obj, tag)
        val weakReference = WatchedReference(
            key = key,
            weakReference = WeakReference(obj, referenceQueue),
            className = obj.javaClass.name,
            timestamp = System.currentTimeMillis()
        )
        watchedReferences[key] = weakReference
        objectToKey[obj] = key

    }

    private fun buildKey(obj: Any, tag: String): String {
        return if (tag.isNotEmpty()) {
            "${tag}_${UUID.randomUUID()}"
        } else {
            "${obj.javaClass.name}_${UUID.randomUUID()}"
        }
    }

    private fun scheduleLeakCheck() {
        if (isCheckingScheduled) return
        isCheckingScheduled = true

        scope.launch {
            kotlinx.coroutines.delay(config.watchDelayMillis)
            performLeakCheck()
            isCheckingScheduled = false
        }

    }

    private fun performLeakCheck() {
        removeWeaklyReachableObjects()

        val shouldGc: Boolean = shouldTriggerGc()
        if (shouldGc) {
            triggerGc()
            removeWeaklyReachableObjects() // GC后再清理一次
        }

        //检测泄漏（还留在 retainedKeys 的就是嫌疑）
        checkLeaks()
    }

    private fun removeWeaklyReachableObjects() {
        var ref = referenceQueue.poll()
        while (ref != null) {
            if (ref is WatchedReference) {
                val key = ref.key
                watchedReferences.remove(key)
                retainedKeys.remove(key) // 从可疑池移除
                objectToKey.entries.removeIf { it.value == key }
            }
            ref = referenceQueue.poll()
        }
    }

    private fun shouldTriggerGc(): Boolean {
        if (isAppInBack) return true
        val now = System.currentTimeMillis()
        val retainedCount = retainedKeys.size
        return (retainedCount > retainedVisibleThreshold) && (now - lastGcTime > GC_THROTTLE_MS)
    }

    private fun checkLeaks() {
        val now = System.currentTimeMillis()
        for (key in retainedKeys) {
            val ref = watchedReferences[key]
            if (ref != null) {
                // 这里可以添加更多的泄漏分析逻辑，比如模式识别等
                println("可能泄漏: ${ref.className} (key=$key, retained for ${now - ref.timestamp} ms)")
            }
        }
    }

    private fun triggerGc() {
        System.gc()
        System.runFinalization()
    }

    override fun onActivityStarted(p0: Activity) {
        startedActivityCount++
        isAppInBack = false
    }
    override fun onActivityResumed(p0: Activity) {    }
    override fun onActivityPaused(p0: Activity) {    }
    override fun onActivityStopped(p0: Activity) {
        startedActivityCount--
        if (startedActivityCount == 0) {
            isAppInBack = true
            scheduleLeakCheck()
        }
    }

    override fun onActivitySaveInstanceState(p0: Activity, p1: Bundle) {    }
}