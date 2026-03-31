package com.example.liteleakcanary.config

import android.content.Context
import java.io.File

data class LeakConfig(
    val context: Context,
    val heapDumpDirectory: File, //hprof堆转储文件
    val maxHeapDumpFiles: Int = 10,  //最大文件数
    val watchDelayMillis: Long = 5000, //给GC留出的回收时间
    val enableAutoDump: Boolean = true, //是否生成堆转储
    val enablePatternDetection: Boolean = true, //模式识别，是否是重复泄露
    val retainedVisibleThreshold: Int = 5, //达到该数量后才进行GC
    val GC_THROTTLE_MS: Long = 5_000L, //等待GC的时间
    val enableFragmentDetection: Boolean = true,
    val enableActivityDetection: Boolean = true,
    // Service监控配置
    val enableServiceDetection: Boolean = true,
    val serviceWatchDelayMillis: Long = 3000, // Service监控的延迟时间
    val serviceDetectionStrategy: ServiceDetectionStrategy = ServiceDetectionStrategy.HOOK_HANDLER
) {
    companion object {
        fun default(context: Context): LeakConfig {
            //创建应用私有目录
            val heapDumpDir = File(context.filesDir, "leakcanary_heap_dumps").apply {
                mkdirs()
            }
            return LeakConfig(
                context = context,
                heapDumpDirectory = heapDumpDir
            )
        }
    }
}

/**
 * Service检测策略
 */
enum class ServiceDetectionStrategy {
    HOOK_HANDLER,      // Hook Handler拦截STOP_SERVICE消息
    LIFE_CYCLE_MONITOR // 使用ServiceConnection监控（实验性）
}