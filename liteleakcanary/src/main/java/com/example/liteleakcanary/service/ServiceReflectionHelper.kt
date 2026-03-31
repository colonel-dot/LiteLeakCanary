package com.example.liteleakcanary.service

import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.util.Log
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Service相关隐藏API的反射工具类
 */
internal object ServiceReflectionHelper {

    private const val TAG = "ServiceReflectionHelper"

    private var activityThreadClass: Class<*>? = null
    private var mHField: Field? = null
    private var mServicesField: Field? = null
    private var initialized = false

    // 消息常量 - 不同Android版本的STOP_SERVICE消息码
    private const val STOP_SERVICE_API_28 = 116  // Android P (API 28)
    private const val STOP_SERVICE_API_29 = 117  // Android Q (API 29)
    private const val STOP_SERVICE_API_30 = 118  // Android R (API 30)
    private const val STOP_SERVICE_API_31 = 119  // Android S (API 31)
    private const val STOP_SERVICE_API_33 = 120  // Android T (API 33)

    /**
     * 初始化反射工具类
     */
    fun initialize(): Boolean {
        if (initialized) return true

        return try {
            // 尝试初始化FreeReflection（如果可用）
            initFreeReflectionIfNeeded()

            // 预加载必要的类
            preloadClasses()
            initialized = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "ServiceReflectionHelper initialization failed: ${e.message}")
            false
        }
    }

    /**
     * 获取STOP_SERVICE消息码
     */
    fun getStopServiceMessageCode(): Int {
        return when (Build.VERSION.SDK_INT) {
            Build.VERSION_CODES.P -> STOP_SERVICE_API_28
            Build.VERSION_CODES.Q -> STOP_SERVICE_API_29
            Build.VERSION_CODES.R -> STOP_SERVICE_API_30
            in Build.VERSION_CODES.S..Build.VERSION_CODES.S_V2 -> STOP_SERVICE_API_31
            Build.VERSION_CODES.TIRAMISU -> STOP_SERVICE_API_33
            else -> {
                // 默认使用最新版本或根据SDK_INT推断
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    STOP_SERVICE_API_33
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    STOP_SERVICE_API_31
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    STOP_SERVICE_API_30
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    STOP_SERVICE_API_29
                } else {
                    STOP_SERVICE_API_28
                }
            }
        }
    }

    /**
     * 获取ActivityThread实例
     */
    fun getActivityThread(): Any? {
        return try {
            val clazz = getActivityThreadClass()
            val method = clazz.getDeclaredMethod("currentActivityThread")
            method.isAccessible = true
            method.invoke(null)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get ActivityThread: ${e.message}")
            null
        }
    }

    /**
     * 获取Handler (mH)
     */
    fun getHandler(activityThread: Any): Handler? {
        return try {
            val field = getMhField()
            field.isAccessible = true
            field.get(activityThread) as? Handler
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get Handler (mH): ${e.message}")
            null
        }
    }

    /**
     * 获取mServices Map
     */
    fun getServicesMap(activityThread: Any): Map<IBinder, Any>? {
        return try {
            val field = getMServicesField()
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            field.get(activityThread) as? Map<IBinder, Any>
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get mServices map: ${e.message}")
            null
        }
    }

    /**
     * 根据Token获取Service实例
     */
    fun getServiceByToken(token: IBinder): Any? {
        return try {
            val activityThread = getActivityThread() ?: return null
            val servicesMap = getServicesMap(activityThread) ?: return null
            servicesMap[token]
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get service by token: ${e.message}")
            null
        }
    }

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

    // 私有方法：延迟初始化反射字段

    private fun preloadClasses() {
        // 预加载常用类，减少后续反射的延迟
        getActivityThreadClass()
        getMhField()
        getMServicesField()
    }

    private fun initFreeReflectionIfNeeded() {
        // 如果Android 11+，尝试初始化FreeReflection
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                // FreeReflection库的初始化
                // 注意：实际使用时需要根据FreeReflection库的API进行调整
                // Reflection.unseal() 或其他初始化方法
                Log.d(TAG, "FreeReflection support may be needed for API ${Build.VERSION.SDK_INT}")
            } catch (e: Exception) {
                Log.w(TAG, "FreeReflection initialization failed: ${e.message}")
            }
        }
    }

    private fun getActivityThreadClass(): Class<*> {
        if (activityThreadClass == null) {
            activityThreadClass = Class.forName("android.app.ActivityThread")
        }
        return activityThreadClass!!
    }

    private fun getMhField(): Field {
        if (mHField == null) {
            mHField = getActivityThreadClass().getDeclaredField("mH")
        }
        return mHField!!
    }

    private fun getMServicesField(): Field {
        if (mServicesField == null) {
            mServicesField = getActivityThreadClass().getDeclaredField("mServices")
        }
        return mServicesField!!
    }
}