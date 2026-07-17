package com.example.liteleaklint

import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.JavaContext
import org.jetbrains.uast.UClass

/**
 * 所有泄漏检测器的共享基类。
 *
 * 当前仅提供 isAndroidComponent 公共判断——随着检测器种类增加，
 * 可在此继续抽取更多公共逻辑（如引用链追踪、假阳性过滤等）。
 */
abstract class BaseLeakDetector : Detector(), Detector.UastScanner {

    companion object {
        /**
         * 判断给定类是否是 Android 生命周期组件
         * （Activity / Fragment / Service / View / Context）。
         *
         * 只有这些组件的实例被长生命周期对象意外持有时才会导致泄漏。
         */
        @JvmStatic
        fun isAndroidComponent(context: JavaContext, clazz: UClass): Boolean {
            val evaluator = context.evaluator
            return evaluator.extendsClass(clazz, "android.app.Activity", true) ||
                    evaluator.extendsClass(clazz, "androidx.fragment.app.Fragment", true) ||
                    evaluator.extendsClass(clazz, "android.app.Fragment", true) ||
                    evaluator.extendsClass(clazz, "android.app.Service", true) ||
                    evaluator.extendsClass(clazz, "android.view.View", true) ||
                    evaluator.extendsClass(clazz, "android.content.Context", true)
        }
    }
}
