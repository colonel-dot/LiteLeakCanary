package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiRecursiveElementVisitor
import org.jetbrains.uast.UAnonymousClass
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.UNamedExpression
import org.jetbrains.uast.getContainingUClass

/**
 * 检测 Handler 导致的内存泄漏：
 *
 * 1. Activity/Fragment/Service/View 中的非静态 Handler（最常见）
 * 2. Handler.post/postDelayed/sendMessageDelayed 调用，
 *    当匿名 Runnable/Lambda 内部引用了外部类 this 时
 * 3. View.post/postDelayed 调用（本质也是 Handler 延时任务，
 *    同样持有外部 Activity/Fragment 引用）
 *
 * 改进点（相比初版）：
 * - 新增 View.post/postDelayed 检测（初版仅覆盖 Handler 方法）
 * - 修复 UNamedExpression 包装导致 Lambda 检测失效的 bug
 */
class HandlerLeakDetector : BaseLeakDetector() {

    companion object {
        private const val HANDLER_FQN = "android.os.Handler"
        private const val VIEW_FQN = "android.view.View"

        val ISSUE: Issue = Issue.create(
            id = "HandlerLeak",
            briefDescription = "Handler/View 延时任务可能导致内存泄漏",
            explanation = "非静态 Handler 或其 post/postDelayed/sendMessageDelayed 的" +
                    "Runnable/Callback 可能持有 Activity/Fragment/Service 引用，\n" +
                    "同理 View.post/postDelayed 内部使用 Handler 实现延时，\n" +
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

    private inner class HandlerVisitor(
        private val context: JavaContext
    ) : UElementHandler() {

        // === 检测 1：非静态 Handler 子类 ===
        override fun visitClass(node: UClass) {
            // 跳过匿名类（等 visitCallExpression 处理）
            if (node is UAnonymousClass) return

            if (!context.evaluator.extendsClass(node, HANDLER_FQN, false))
                return

            // 找到最内层包裹的 Android 组件
            val outer = node.getContainingUClass() ?: return
            if (!isAndroidComponent(context, outer)) return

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

        // === 检测 2：new Handler(...) / view.post / handler.postDelayed 等 ===
        override fun visitCallExpression(node: UCallExpression) {
            val method = node.resolve() ?: return

            // -- A. Handler 构造调用 --
            if (method.isConstructor &&
                method.containingClass?.qualifiedName == HANDLER_FQN
            ) {
                checkHandlerConstructor(node)
                return
            }

            // -- B. postDelayed / sendMessageDelayed on Handler --
            val name = method.name
            if ((name == "postDelayed" || name == "post" ||
                        name == "sendMessageDelayed" || name == "sendMessage" ||
                        name == "postAtTime" || name == "sendMessageAtTime") &&
                context.evaluator.isMemberInSubClassOf(method, HANDLER_FQN, true)
            ) {
                checkDelayedMessage(node, "Handler")
                return
            }

            // -- C. View.post / View.postDelayed（内部通过 Handler 实现） --
            if ((name == "postDelayed" || name == "post") &&
                context.evaluator.isMemberInSubClassOf(method, VIEW_FQN, true)
            ) {
                checkDelayedMessage(node, "View")
            }
        }

        private fun checkHandlerConstructor(node: UCallExpression) {

            val enclosingClass = node.getContainingUClass() ?: return
            if (!isAndroidComponent(context, enclosingClass)) return
            if (hasHandlerCleanupCall(enclosingClass)) {
                return
            }

            context.report(
                ISSUE, node, context.getLocation(node),
                "直接在 ${enclosingClass.name} 中实例化 Handler，" +
                        "建议使用静态内部类 + WeakReference 或 Lifecycle-aware 封装"
            )
        }

        /**
         * 检查 Handler/View 的延时任务调用，判定传入的 Runnable/Lambda 是否隐式持有外部引用。
         *
         * 改进：若在所在类中检测到 removeCallbacksAndMessages / removeCallbacks 清理调用，
         * 则认为开发者已正确处理，不再报告假阳性。
         *
         * @param ownerType "Handler" 或 "View"，用于提示信息
         */
        private fun checkDelayedMessage(node: UCallExpression, ownerType: String) {
            val containingClass = node.getContainingUClass() ?: return
            if (!BaseLeakDetector.isAndroidComponent(context, containingClass)) return

            // 若所在类中已存在 Handler 清理调用（如 onDestroy 中的 removeCallbacksAndMessages），
            // 则认为开发者已正确处理，跳过报告
            if (hasHandlerCleanupCall(containingClass)) return

            val firstArg = node.valueArguments.firstOrNull() ?: return

            // UNamedExpression 包装了实际参数表达式，
            // 需要取其 .expression 才能正确判断类型
            val actualExpr = if (firstArg is UNamedExpression) {
                firstArg.expression
            } else {
                firstArg
            }

            val isLambdaOrAnonymous = actualExpr is ULambdaExpression ||
                    actualExpr is UAnonymousClass

            if (isLambdaOrAnonymous) {
                context.report(
                    ISSUE, node, context.getLocation(node),
                    "$ownerType.${node.methodName ?: "延时任务"} 的 Lambda/Runnable 可能持有" +
                            "${containingClass.name} 引用，" +
                            "建议在 onDestroy 中调用 removeCallbacksAndMessages(null) 或 removeCallbacks(null)"
                )
            }
        }

        /**
         * 检查 UClass 中是否存在 Handler 清理调用。
         *
         * 使用 IntelliJ PSI 递归访问者遍历整个 PSI 树，在叶子节点级别精确匹配
         * removeCallbacksAndMessages / removeCallbacks 这两个方法名。
         *
         * 不依赖 sourcePsi.text（可能被截断）、uastBody（Kotlin 中经常为 null）
         * 或 UAST method 迭代（可能未完全解析），是 gold-standard 方案。
         */
        private fun hasHandlerCleanupCall(clazz: UClass): Boolean {
            var found = false
            clazz.sourcePsi?.accept(object : PsiRecursiveElementVisitor() {
                override fun visitElement(element: PsiElement) {
                    super.visitElement(element)
                    if(found) return
                    val call = element as? org.jetbrains.uast.UCallExpression
                    if(call != null) {
                        val name = call.methodName
                        if(name == "removeCallbacksAndMessages" || name == "removeCallbacks") {
                            found = true
                        }
                    }
                }
            })
            return found
        }
    }
}
