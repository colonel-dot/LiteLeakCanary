package com.example.liteleakcanary.service

import android.os.Handler
import android.os.IBinder
import android.os.Message
import android.util.Log
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Handler Hook管理器
 * 通过动态代理拦截STOP_SERVICE消息
 */
internal class HandlerHookManager(
    private val originalHandler: Handler,
    private val onServiceStopCallback: (IBinder) -> Unit
) {

    private val TAG = "HandlerHookManager"

    private var hooked = false
    private var callbackField: Field? = null

    /**
     * 安装Hook
     */
    fun installHook(): Boolean {
        if (hooked) {
            Log.d(TAG, "Hook already installed")
            return true
        }

        return try {
            // 获取mCallback字段
            val field = getCallbackField()
            field.isAccessible = true

            // 创建代理Callback
            val originalCallback = field.get(originalHandler) as? Handler.Callback
            val proxyCallback = createProxyCallback(originalCallback)

            // 设置代理Callback
            field.set(originalHandler, proxyCallback)
            hooked = true
            Log.d(TAG, "Handler hook installed successfully")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to install handler hook: ${e.message}")
            false
        }
    }

    /**
     * 移除Hook
     */
    fun removeHook(): Boolean {
        if (!hooked) {
            Log.d(TAG, "Hook not installed, nothing to remove")
            return false
        }

        return try {
            val field = getCallbackField()
            field.isAccessible = true
            val currentCallback = field.get(originalHandler)

            // 如果是我们的代理，恢复原始Callback
            if (currentCallback is Proxy && Proxy.getInvocationHandler(currentCallback) is HandlerCallbackProxy) {
                val handler = Proxy.getInvocationHandler(currentCallback) as HandlerCallbackProxy
                field.set(originalHandler, handler.originalCallback)
                Log.d(TAG, "Handler hook removed successfully")
            } else {
                Log.w(TAG, "Current callback is not our proxy, cannot safely remove hook")
            }

            hooked = false
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove handler hook: ${e.message}")
            false
        }
    }

    /**
     * 检查Hook是否已安装
     */
    fun isHooked(): Boolean = hooked

    private fun getCallbackField(): Field {
        if (callbackField == null) {
            callbackField = Handler::class.java.getDeclaredField("mCallback")
        }
        return callbackField!!
    }

    private fun createProxyCallback(originalCallback: Handler.Callback?): Handler.Callback {
        val proxy = HandlerCallbackProxy(originalCallback, onServiceStopCallback)
        return Proxy.newProxyInstance(
            Handler.Callback::class.java.classLoader,
            arrayOf(Handler.Callback::class.java),
            proxy
        ) as Handler.Callback
    }

    /**
     * Handler.Callback的动态代理
     */
    private class HandlerCallbackProxy(
        val originalCallback: Handler.Callback?,
        private val onServiceStopCallback: (IBinder) -> Unit
    ) : InvocationHandler {

        private val TAG = "HandlerCallbackProxy"

        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Boolean {
            // 只处理handleMessage方法
            if (method.name != "handleMessage" || args == null || args.isEmpty()) {
                // 如果不是handleMessage方法，调用原始Callback（如果有）
                return if (originalCallback != null) {
                    method.invoke(originalCallback, args)
                } else {
                    false
                } as Boolean
            }

            val message = args[0] as? Message ?: return false

            try {
                // 检查是否是STOP_SERVICE消息
                val stopServiceCode = ServiceReflectionHelper.getStopServiceMessageCode()
                if (message.what == stopServiceCode) {
                    // 提取Token
                    val token = message.obj as? IBinder
                    if (token != null) {
                        Log.d(TAG, "Intercepted STOP_SERVICE message with token: $token")
                        onServiceStopCallback(token)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing message: ${e.message}")
            }

            // 调用原始Callback
            return try {
                originalCallback?.handleMessage(message) ?: false
            } catch (e: Exception) {
                Log.e(TAG, "Error in original callback: ${e.message}")
                false
            }
        }
    }
}