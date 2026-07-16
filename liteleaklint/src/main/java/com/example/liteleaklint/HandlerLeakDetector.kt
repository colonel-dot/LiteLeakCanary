package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UAnonymousClass
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.getContainingUClass

/**
 * 检测 Handler 导致的内存泄漏：
 *
 * 1. Activity/Fragment/Service/View 中的非静态 Handler（最常见）
 * 2. Handler.post/postDelayed/sendMessageDelayed 调用，
 *    当匿名 Runnable/Lambda 内部引用了外部类 this 时
 *
 * 面试点：
 * - 修复了第一版的假阳性：构造检查只在 Android 组件内部触发
 * - 覆盖了 Lambda/匿名类的隐式引用（第一版缺失）
 */
class HandlerLeakDetector : BaseLeakDetector() {

    companion object {
        private const val HANDLER_FQN = "android.os.Handler"

        val ISSUE: Issue = Issue.create(
            id = "HandlerLeak",
            briefDescription = "Handler 可能导致内存泄漏",
            explanation = "非静态 Handler 或其 post/postDelayed/sendMessageDelayed 的" +
                    "Runnable/Callback 可能持有 Activity/Fragment/Service 引用，\n" +
                    "如果在 onDestroy 中未调用 removeCallbacksAndMessages(null) 或" +
                    "使用静态内部类 + WeakReference，将导致内存泄漏。",
            category = Category.PERFORMANCE,
            priority = 7,
            severity = Severity.WARNING,
            implementation = Implementation(
                HandlerLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )
    }

    override fun getApplicableUastTypes() = listOf(
        UClass::class.java,
        UCallExpression::class.java
    )

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return HandlerVisitor(context)
    }

    // ── Visitor ──────────────────────────────────────────────────

    private inner class HandlerVisitor(private val context: JavaContext) : UElementHandler() {

        // === 检测 1：非静态 Handler 子类 ===
        override fun visitClass(node: UClass) {
            // 跳过匿名类（等 visitCallExpression 处理）
            if (node is UAnonymousClass) return

            if (!context.evaluator.extendsClass(node, HANDLER_FQN, false))
                return

            // 找到最内层包裹的 Android 组件
            val outer = node.getContainingUClass() ?: return
            if (!BaseLeakDetector.isAndroidComponent(context, outer)) return

            // 静态内部类安全
            if (node.isStatic) return

            // 自身就是系统类（不可能）
            val ownName = node.qualifiedName ?: ""
            if (ownName.startsWith("android.") || ownName.startsWith("androidx.")) return

            context.report(
                ISSUE, node, context.getNameLocation(node),
                "非静态 Handler 子类持有外部 ${outer.name} 引用，" +
                        "建议改为 static class + WeakReference"
            )
        }

        // === 检测 2：new Handler(Callback) / Handler(Looper) 构造 ===
        // === 检测 3：handler.postDelayed / sendMessageDelayed ===
        override fun visitCallExpression(node: UCallExpression) {
            val method = node.resolve() ?: return

            // -- A. Handler 构造调用 --
            if (method.isConstructor &&
                method.containingClass?.qualifiedName == HANDLER_FQN
            ) {
                checkHandlerConstructor(node)
                return
            }

            // -- B. postDelayed / sendMessageDelayed --
            val name = method.name
            if ((name == "postDelayed" || name == "post" ||
                        name == "sendMessageDelayed" || name == "sendMessage") &&
                context.evaluator.isMemberInSubClassOf(method, HANDLER_FQN, true)
            ) {
                checkDelayedMessage(node)
            }
        }

        private fun checkHandlerConstructor(node: UCallExpression) {
            val enclosingClass = node.getContainingUClass() ?: return
            if (!BaseLeakDetector.isAndroidComponent(context, enclosingClass)) return

            context.report(
                ISSUE, node, context.getLocation(node),
                "直接在 ${enclosingClass.name} 中实例化 Handler，" +
                        "建议使用静态内部类 + WeakReference 或 Lifecycle-aware 封装"
            )
        }

        private fun checkDelayedMessage(node: UCallExpression) {
            val containingClass = node.getContainingUClass() ?: return
            if (!BaseLeakDetector.isAndroidComponent(context, containingClass)) return

            // 检查是否有 Runnable 参数（匿名类或 Lambda）
            val arg = node.valueArguments.firstOrNull() ?: return

            // UCallExpression.valueArguments 返回 UNamedExpression，取其表达式
            val argExpr = node.valueArguments.firstOrNull()
            val isLambdaOrAnonymous = argExpr is ULambdaExpression ||
                    (argExpr != null &&
                            argExpr.asRenderString().contains("object :"))

            if (isLambdaOrAnonymous) {
                context.report(
                    ISSUE, node, context.getLocation(node),
                    "Handler.postDelayed/sendMessageDelayed 的 Lambda/Runnable 可能持有" +
                            "${containingClass.name} 引用，" +
                            "建议在 onDestroy 中 removeCallbacksAndMessages(null)"
                )
            }
        }
    }
}
