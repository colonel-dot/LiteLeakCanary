package com.example.liteleakcanary.service

import android.os.Build
import android.util.Log
import com.example.liteleakcanary.config.ServiceDetectionStrategy

/**
 * Service监控兼容性检查工具类
 */
object ServiceCompat {

    private const val TAG = "ServiceCompat"

    /**
     * 检查Service监控是否可用
     */
    fun isServiceMonitoringAvailable(): Boolean {
        return try {
            // 检查必要的类是否存在
            Class.forName("android.app.ActivityThread")
            Class.forName("android.os.Handler")
            true
        } catch (e: ClassNotFoundException) {
            Log.w(TAG, "Required classes not found for service monitoring")
            false
        }
    }

    /**
     * 获取支持的Service监控策略
     */
    fun getAvailableStrategies(): List<ServiceDetectionStrategy> {
        val strategies = mutableListOf<ServiceDetectionStrategy>()

        if (isHookHandlerAvailable()) {
            strategies.add(ServiceDetectionStrategy.HOOK_HANDLER)
        }

        // 可以添加其他策略的检查
        if (isLifecycleMonitorAvailable()) {
            strategies.add(ServiceDetectionStrategy.LIFE_CYCLE_MONITOR)
        }

        return strategies
    }

    /**
     * 检查Hook Handler策略是否可用
     */
    fun isHookHandlerAvailable(): Boolean {
        return try {
            // 检查反射访问是否可能
            val activityThread = ServiceReflectionHelper.getActivityThread()
            val handler = ServiceReflectionHelper.getHandler(activityThread ?: return false)
            handler != null
        } catch (e: Exception) {
            Log.w(TAG, "Hook handler strategy not available: ${e.message}")
            false
        }
    }

    /**
     * 检查生命周期监控策略是否可用
     */
    fun isLifecycleMonitorAvailable(): Boolean {
        // 目前这是一个实验性策略
        // 可以检查ServiceConnection等API的可用性
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.ICE_CREAM_SANDWICH
    }

    /**
     * 获取推荐的服务监控策略
     */
    fun getRecommendedStrategy(): ServiceDetectionStrategy? {
        val availableStrategies = getAvailableStrategies()

        // 优先选择HOOK_HANDLER策略
        if (availableStrategies.contains(ServiceDetectionStrategy.HOOK_HANDLER)) {
            return ServiceDetectionStrategy.HOOK_HANDLER
        }

        // 其次选择LIFE_CYCLE_MONITOR
        if (availableStrategies.contains(ServiceDetectionStrategy.LIFE_CYCLE_MONITOR)) {
            return ServiceDetectionStrategy.LIFE_CYCLE_MONITOR
        }

        return null
    }

    /**
     * 检查当前Android版本是否需要FreeReflection
     */
    fun needsFreeReflection(): Boolean {
        // Android 11 (API 30) 及以上版本需要处理隐藏API限制
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    }

    /**
     * 获取Service监控的版本兼容性信息
     */
    fun getCompatibilityInfo(): String {
        return buildString {
            append("Service Monitoring Compatibility Info:\n")
            append("- Android API Level: ${Build.VERSION.SDK_INT}\n")
            append("- Service monitoring available: ${isServiceMonitoringAvailable()}\n")
            append("- Available strategies: ${getAvailableStrategies().joinToString()}\n")
            append("- Recommended strategy: ${getRecommendedStrategy() ?: "None"}\n")
            append("- Needs FreeReflection: ${needsFreeReflection()}\n")
            append("- Hook handler available: ${isHookHandlerAvailable()}")
        }
    }

    /**
     * 记录兼容性信息到日志
     */
    fun logCompatibilityInfo() {
        Log.d(TAG, getCompatibilityInfo())
    }
}