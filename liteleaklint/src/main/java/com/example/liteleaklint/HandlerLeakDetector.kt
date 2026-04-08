package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UElement

private const val TAG = "HandlerLeakDetector"

const val ISSUE_ID = "HandlerLeak"
const val ISSUE_DESCRIPTION = "Handler可能导致内存泄漏"
const val ISSUE_EXPLANATION = "Handler持有外部类引用，可能导致内存泄漏。建议使用静态内部类或弱引用来避免泄漏。"

class HandlerLeakDetector: Detector(), Detector.UastScanner {

    companion object {
        val ISSUE = Issue.create(
            id = ISSUE_ID,
            briefDescription = ISSUE_DESCRIPTION,
            explanation = ISSUE_EXPLANATION,
            category = Category.PERFORMANCE,
            priority = 6,
            severity = Severity.WARNING,
            implementation = Implementation(
                HandlerLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )
    }

    override fun getApplicableUastTypes(): List<Class<out UElement>>? {
        // 关注类定义和匿名内部类
        return listOf(
            UClass::class.java,
            UCallExpression::class.java,
        )
    }

    //用来处理 UAST 节点的 回调处理器
    override fun createUastHandler(context: JavaContext): UElementHandler {
        return object : UElementHandler() {
            override fun visitClass(node: UClass) {

                println("visit class: ${node.name}")

                // 检查是否是 Handler 的子类
                if (!context.evaluator.extendsClass(node, "android.os.Handler", true)) {
                    println("检测到了非Handler的子类: ${node.name}")
                    return
                }

                //  如果是顶层类（Top-level class），不会持有外部引用，无泄漏风险
                val containingClass = node.containingClass ?: return

                //  检查是否是静态内部类
                // 匿名内部类 node.isStatic 始终为 false
                if (node.isStatic) {
                    return
                }

                // 只有当外部类是像 Activity/Service/Fragment 等生命周期组件时，风险才最大
                // 这里简单化处理：只要它是非静态内部类就报警
                context.report(
                    ISSUE,
                    node,
                    context.getNameLocation(node),
                    "非静态内部类或匿名类 Handler 可能导致内存泄漏"
                )
            }

            override fun visitCallExpression(node: UCallExpression) {
                val method = node.resolve() ?: return
                if (!context.evaluator.isMemberInSubClassOf(method, "android.os.Handler", true) || !method.isConstructor) {
                    return
                }

                // 检查参数中是否有 Lambda 或 匿名内部类作为 Callback
                // Handler(Looper, Callback) -> 检查第二个参数
                node.valueArguments.forEach { arg ->
                    // 如果参数是 Lambda 且捕获了外部引用
                    if (arg is org.jetbrains.uast.ULambdaExpression) {
                        // 这里通常需要更复杂的逻辑来判断 Lambda 是否捕获了外部 Activity 引用
                        // 但简单起见，只要在非静态环境下创建这种 Handler，就可以提醒
                        context.report(ISSUE, node, context.getLocation(node), "这种 Handler 回调可能会隐式持有外部引用")
                    }
                }
            }

        }
    }

}