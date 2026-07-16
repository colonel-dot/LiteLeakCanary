package com.example.liteleaklint

import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.JavaContext
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UVariable
import org.jetbrains.uast.getContainingUClass

/**
 * 所有泄漏检测器的共享基类，提供公共判断方法。
 *
 * 面试点：
 * - 抽取公共逻辑减少重复（单一职责 + DRY）
 * - 方便后续扩展新的检测器种类
 */
abstract class BaseLeakDetector : Detector(), Detector.UastScanner {

    companion object {
        /**
         * 判断给定类是否是 Android 生命周期组件（Activity / Fragment / Service / View）。
         * 只有这些组件的实例被意外持有才会导致泄漏。
         */
        fun isAndroidComponent(context: JavaContext, clazz: UClass): Boolean {
            val evaluator = context.evaluator
            return evaluator.extendsClass(clazz, "android.app.Activity", true) ||
                    evaluator.extendsClass(clazz, "androidx.fragment.app.Fragment", true) ||
                    evaluator.extendsClass(clazz, "android.app.Fragment", true) ||
                    evaluator.extendsClass(clazz, "android.app.Service", true) ||
                    evaluator.extendsClass(clazz, "android.view.View", true) ||
                    evaluator.extendsClass(clazz, "android.content.Context", true)
        }

        /**
         * 判断给定类是否拥有生命周期语义（含 LifecycleOwner / ViewModel）。
         * 用于更广范围的泄漏风险判断——除四大组件外，
         * ViewModel、自定义 View、Presenter 等也应被关注。
         */
        fun hasLifecycleAwareness(context: JavaContext, clazz: UClass): Boolean {
            if (isAndroidComponent(context, clazz)) return true
            val evaluator = context.evaluator
            return evaluator.implementsInterface(clazz, "androidx.lifecycle.LifecycleOwner", true) ||
                    evaluator.extendsClass(clazz, "androidx.lifecycle.ViewModel", true)
        }

        private val ANDROID_LIFECYCLE_COMPONENTS = setOf(
            "android.app.Activity",
            "androidx.fragment.app.Fragment",
            "android.app.Fragment",
            "android.app.Service",
            "android.view.View"
        )
    }

    /**
     * 返回包裹 UClass 的最内层 Android 组件（Activity/Fragment/Service/View），
     * 若不存在则返回 null。
     */
    protected fun findEnclosingComponent(context: JavaContext, clazz: UClass): UClass? {
        var current: UClass? = clazz
        while (current != null) {
            val outer = current.getContainingUClass() ?: break
            if (isAndroidComponent(context, outer)) return outer
            current = outer
        }
        return null
    }

    /**
     * 判断一个字段变量是否持有 Activity Context 而非 Application Context。
     */
    protected fun isContextTypeField(field: UVariable): Boolean {
        val typeName = field.type.canonicalText
        return typeName == "android.content.Context" ||
                typeName.contains("Activity") ||
                typeName.contains("Context")
    }
}
