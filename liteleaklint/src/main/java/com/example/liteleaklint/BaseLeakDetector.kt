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
        /** UAST 组件 FQN 列表 */
        private val COMPONENT_FQNS = arrayOf(
            "android.app.Activity",
            "androidx.fragment.app.Fragment",
            "android.app.Fragment",
            "android.app.Service",
            "android.view.View",
            "android.content.Context"
        )

        /**
         * 判断给定 UClass 是否是 Android 生命周期组件
         * （Activity / Fragment / Service / View / Context）。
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

        /**
         * 基于 PsiClass 继承链的组件判断。
         * 用于 evaluator.findClass() 返回 PsiClass 的场景。
         */
        @JvmStatic
        fun isAndroidComponent(psiClass: com.intellij.psi.PsiClass): Boolean {
            for (target in COMPONENT_FQNS) {
                if (isAssignableTo(psiClass, target)) return true
            }
            return false
        }

        /** 递归检查 psiClass 是否可赋值给 targetFqn */
        private fun isAssignableTo(
            psiClass: com.intellij.psi.PsiClass,
            targetFqn: String
        ): Boolean {
            if (psiClass.qualifiedName == targetFqn) return true
            for (superClass in psiClass.supers) {
                if (superClass.qualifiedName == targetFqn ||
                    isAssignableTo(superClass, targetFqn)
                ) {
                    return true
                }
            }
            return false
        }
    }
}
