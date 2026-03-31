package com.example.liteleakcanary.core

import android.os.IBinder
import android.util.Log
import com.example.liteleakcanary.config.LeakConfig
import com.example.liteleakcanary.model.LeakType
import com.example.liteleakcanary.service.HandlerHookManager
import com.example.liteleakcanary.service.ServiceCompat
import com.example.liteleakcanary.service.ServiceReflectionHelper

/**
 * Service内存泄漏监控器
 */
internal class ServiceWatcher(
    private val config: LeakConfig,
    private val refWatcher: RefWatcher
) {

    private val TAG = "ServiceWatcher"

    private var handlerHookManager: HandlerHookManager? = null
    private var initialized = false

    /**
     * 初始化Service监控
     */
    fun initialize(): Boolean {
        if (initialized) {
            Log.d(TAG, "ServiceWatcher already initialized")
            return true
        }

        // 检查配置
        if (!config.enableServiceDetection) {
            Log.d(TAG, "Service detection is disabled in config")
            return false
        }

        // 检查兼容性
        if (!ServiceCompat.isServiceMonitoringAvailable()) {
            Log.w(TAG, "Service monitoring is not available on this device")
            return false
        }

        // 根据配置的策略选择实现
        return when (config.serviceDetectionStrategy) {
            com.example.liteleakcanary.config.ServiceDetectionStrategy.HOOK_HANDLER -> initializeHookHandler()
            com.example.liteleakcanary.config.ServiceDetectionStrategy.LIFE_CYCLE_MONITOR -> initializeLifecycleMonitor()
            else -> {
                Log.w(TAG, "Unknown service detection strategy: ${config.serviceDetectionStrategy}")
                false
            }
        }
    }

    /**
     * 停止Service监控
     */
    fun stop() {
        if (!initialized) return

        handlerHookManager?.removeHook()
        handlerHookManager = null
        initialized = false
        Log.d(TAG, "ServiceWatcher stopped")
    }

    /**
     * 检查是否已初始化
     */
    fun isInitialized(): Boolean = initialized

    /**
     * 手动监控Service（用于测试或特殊情况）
     */
    fun watchService(service: Any) {
        if (!config.enableServiceDetection) {
            Log.d(TAG, "Service detection is disabled, not watching service")
            return
        }

        if (!initialized) {
            Log.w(TAG, "ServiceWatcher not initialized, cannot watch service")
            return
        }

        // 使用RefWatcher监控Service，指定类型为SERVICE
        refWatcher.watch(service)
        Log.d(TAG, "Manually watching service: ${service.javaClass.name}")
    }

    /**
     * 使用Hook Handler策略初始化
     */
    private fun initializeHookHandler(): Boolean {
        Log.d(TAG, "Initializing ServiceWatcher with HOOK_HANDLER strategy")

        return try {
            // 初始化反射工具
            if (!ServiceReflectionHelper.initialize()) {
                Log.e(TAG, "Failed to initialize ServiceReflectionHelper")
                return false
            }

            // 获取ActivityThread和Handler
            val activityThread = ServiceReflectionHelper.getActivityThread() ?: run {
                Log.e(TAG, "Failed to get ActivityThread")
                return false
            }

            val handler = ServiceReflectionHelper.getHandler(activityThread) ?: run {
                Log.e(TAG, "Failed to get Handler (mH)")
                return false
            }

            // 创建并安装Hook
            handlerHookManager = HandlerHookManager(handler) { token ->
                onServiceStopped(token)
            }

            val success = handlerHookManager?.installHook() ?: false
            if (success) {
                initialized = true
                Log.d(TAG, "ServiceWatcher initialized successfully with HOOK_HANDLER strategy")
            } else {
                Log.e(TAG, "Failed to install handler hook")
            }

            success
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing ServiceWatcher: ${e.message}", e)
            false
        }
    }

    /**
     * 使用生命周期监控策略初始化（实验性）
     */
    private fun initializeLifecycleMonitor(): Boolean {
        Log.d(TAG, "Initializing ServiceWatcher with LIFE_CYCLE_MONITOR strategy (experimental)")

        // 这是一个占位实现，实际需要更复杂的ServiceConnection监控
        // 目前返回false，因为这不是主要实现
        Log.w(TAG, "LIFE_CYCLE_MONITOR strategy is not fully implemented yet")
        return false
    }

    /**
     * Service停止时的回调
     */
    private fun onServiceStopped(token: IBinder) {
        if (!config.enableServiceDetection) return

        Log.d(TAG, "Service stopped, token: $token")

        // 根据Token获取Service实例
        val service = ServiceReflectionHelper.getServiceByToken(token)
        if (service == null) {
            Log.w(TAG, "Failed to get service instance for token: $token")
            return
        }

        Log.d(TAG, "Detected service stop: ${service.javaClass.name}")

        // 交给RefWatcher监控
        refWatcher.watch(service)

        // 可以根据配置调整延迟时间
        // 这里依赖RefWatcher内部的scheduleLeakCheck()机制
    }

    /**
     * 获取监控状态信息
     */
    fun getStatus(): String {
        return buildString {
            append("ServiceWatcher Status:\n")
            append("- Initialized: $initialized\n")
            append("- Strategy: ${config.serviceDetectionStrategy}\n")
            append("- Hook installed: ${handlerHookManager?.isHooked() ?: false}\n")
            append("- Service detection enabled: ${config.enableServiceDetection}")
        }
    }

    /**
     * 记录状态信息到日志
     */
    fun logStatus() {
        Log.d(TAG, getStatus())
    }
}