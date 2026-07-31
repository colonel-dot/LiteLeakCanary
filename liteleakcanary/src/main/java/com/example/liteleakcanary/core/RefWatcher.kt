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
import com.example.liteleakcanary.heap.HeapDumpAnalyzer
import com.example.liteleakcanary.heap.HeapDumper
import com.example.liteleakcanary.model.LeakType
import com.example.liteleakcanary.model.WatchedWeakReference
import com.example.liteleakcanary.notify.LeakNotifier
import kotlinx.coroutines.*
import java.lang.ref.ReferenceQueue
import java.util.*
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "RefWatcher"

class RefWatcher(private val config: LeakConfig) :
    Application.ActivityLifecycleCallbacks,
    FragmentManager.FragmentLifecycleCallbacks() {

    private val referenceQueue = ReferenceQueue<Any>()
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Default)

    val heapDumper = HeapDumper(config)
    val heapDumperAnalyzer = HeapDumpAnalyzer()

    private val watchedReferences = ConcurrentHashMap<String, WatchedWeakReference>()
    private var isAppInBack = false
    private var lastGcTime = 0L
    private var isCheckingScheduled = false
    private var startedActivityCount = 0
    private var application: Application? = null

    fun watch(obj: Any) {
        val key = UUID.randomUUID().toString()
        val ref = WatchedWeakReference(
            key = key,
            referent = obj,
            className = obj.javaClass.name,
            timestamp = System.currentTimeMillis(),
            queue = referenceQueue
        )
        watchedReferences[key] = ref
    }

    fun onInstall(application: Application) {
        this.application = application
    }

    fun shutdown() {
        job.cancel()
        application?.unregisterActivityLifecycleCallbacks(this)
        application = null
    }

    internal fun scheduleLeakCheck() {
        Log.d(TAG, "scheduleLeakCheck: 要进一步检测泄露了")
        if (isCheckingScheduled) return
        isCheckingScheduled = true

        scope.launch {
            delay(config.watchDelayMillis)
            performLeakCheck()
            isCheckingScheduled = false
        }
    }

    private suspend fun performLeakCheck() {
        removeWeaklyReachableObjects()

        /*if (shouldTriggerGc()) {
            Log.d(TAG, "performLeakCheck: 要手动GC了")
            triggerGc()
            removeWeaklyReachableObjects()
        }*/
         if (true) {
            Log.d(TAG, "performLeakCheck: 要手动GC了")
            triggerGc()
            removeWeaklyReachableObjects()
        }
        checkAndAnalyzeLeaks()
    }


    private fun removeWeaklyReachableObjects() {
        var ref = referenceQueue.poll()
        while (ref != null) {
            if (ref is WatchedWeakReference) {
                watchedReferences.remove(ref.key)

            }
            ref = referenceQueue.poll()
        }
    }

    private suspend fun checkAndAnalyzeLeaks() {
        Log.d(TAG, "checkAndAnalyzeLeaks: 要分析堆文件了")
        val leakingRefs = watchedReferences.values.filter {
            System.currentTimeMillis() - it.timestamp >= config.watchDelayMillis && it.get() != null
        }

        Log.d(TAG, "checkAndAnalyzeLeaks: 泄漏引用有${leakingRefs.size}个，是${leakingRefs.map { it.className }}")

        if (leakingRefs.isEmpty()) {
            Log.d(TAG, "checkAndAnalyzeLeaks: 没有泄漏，不需要分析，返回")
            return
        }

        val dumpFile = heapDumper.dumpHeap().getOrNull() ?: return
        Log.d(TAG, "checkAndAnalyzeLeaks: 堆文件是 $dumpFile")
        heapDumper.cleanupOldDumps()

        // 一次性传入所有泄漏类名，避免对同一个堆文件重复分析
        val classNames = leakingRefs.map { it.className }.distinct()
        val result = heapDumperAnalyzer.analyzeHeapDump(dumpFile, classNames)
        Log.d(TAG, "checkAndAnalyzeLeaks: 这里的result是$result")
        val leakInfos = result.getOrNull()
        if (!leakInfos.isNullOrEmpty()) {
            LeakNotifier.notifyAll(config.context, leakInfos)
        }

        // 清理所有已分析的泄漏引用
        leakingRefs.forEach { ref ->
            watchedReferences.remove(ref.key)
        }
    }

    private fun shouldTriggerGc(): Boolean {
        if (watchedReferences.isEmpty()) return false
        if (isAppInBack) return true
        val now = System.currentTimeMillis()
        return watchedReferences.size >= config.retainedVisibleThreshold &&
                now - lastGcTime > config.GC_THROTTLE_MS
    }

    private suspend fun triggerGc() {
        repeat(2) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            delay(100)
        }
        lastGcTime = System.currentTimeMillis()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        Log.d(TAG, "onActivityCreated: 监听到了一个活动启动了")
        if (activity is FragmentActivity) {
            activity.supportFragmentManager.registerFragmentLifecycleCallbacks(this, true)
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        Log.d(TAG, "onActivityDestroyed: 监听到活动销毁了")
        if (config.enableActivityDetection) {
            watch(activity)
        }
        scheduleLeakCheck()
    }

    override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
        Log.d(TAG, "onFragmentDestroyed: 监听到碎片销毁了")
        // 移除之前在 onFragmentViewDestroyed 中添加的 View 监控
        // 避免 Fragment 销毁时 View + Fragment 两个条目导致重复分析堆文件
        /*f.view?.let { view ->
            watchedReferences.entries.removeAll { (_, ref) -> ref.get() === view }
        }*/
        watch(f)
        scheduleLeakCheck()
    }

    override fun onFragmentViewDestroyed(fm: FragmentManager, f: Fragment) {
        val view = f.view
        if (view != null) {
            Log.d(TAG, "Fragment View destroyed")
            watch(view)
            scheduleLeakCheck()
        }
    }

    override fun onActivityStarted(a: Activity) {
        Log.d(TAG, "onActivityStarted: 活动加一个")
        startedActivityCount++
        Log.d(TAG, "onActivityStarted: 目前活动数为 $startedActivityCount")
        isAppInBack = false 
    }

    override fun onActivityStopped(a: Activity) {
        startedActivityCount--
        if (startedActivityCount == 0) {
            isAppInBack = true
            scheduleLeakCheck()
        }
    }

    override fun onFragmentAttached(fm: FragmentManager, f: Fragment, context: Context) {
        super.onFragmentAttached(fm, f, context)
        Log.d(TAG, "onFragmentAttached: 监听到了一个碎片创建了")
    }

    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
}