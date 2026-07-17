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
import org.jetbrains.uast.UMethod
import org.jetbrains.uast.getContainingUClass

/**
 * 检测匿名内部类/非静态内部类/Lambda 导致的隐式外部引用泄漏。
 *
 * 覆盖 demo 中的：
 * - MODE_INNER_CLASS (Runnable { this@LeakyActivity... } → 隐式持有外部引用)
 * - MODE_SINGLETON   (setContext(this) → Context 泄漏到单例)
 *
 * 面试点：
 * - 匿名内部类在 Java 字节码中隐式持有外部类引用——这是 Java 开发者常忽略的点
 * - Kotlin Lambda 的"非内联→对象创建→持有外部引用"同样危险
 * - 单例模式中 Context 的误用是高频面试题
 */
class InnerClassLeakDetector : BaseLeakDetector() {

    companion object {
        val ISSUE_ANONYMOUS_LEAK: Issue = Issue.create(
            id = "AnonymousClassLeak",
            briefDescription = "匿名内部类/Lambda 可能隐式持有外部 Activity/Fragment 引用",
            explanation = "Java/Kotlin 的匿名内部类（含非内联 Lambda）会隐式持有外部类的引用。" +
                    "如果将匿名类传递给长生命周期对象（Thread、Handler、单例等），" +
                    "外部 Activity/Fragment 将无法被 GC。",
            category = Category.PERFORMANCE,
            priority = 7,
            severity = Severity.WARNING,
            implementation = Implementation(
                InnerClassLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )

        val ISSUE_SINGLETON_CONTEXT: Issue = Issue.create(
            id = "SingletonContextLeak",
            briefDescription = "单例持有 Activity Context 而非 Application Context",
            explanation = "单例（object / static class）的生命周期与进程一致。" +
                    "若误将 Activity 的 Context 传入单例（而非 ApplicationContext），" +
                    "Activity 将不会被释放。",
            category = Category.PERFORMANCE,
            priority = 8,
            severity = Severity.ERROR,
            implementation = Implementation(
                InnerClassLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )

        val ISSUE_NON_STATIC_INNER: Issue = Issue.create(
            id = "NonStaticInnerClassLeak",
            briefDescription = "非静态内部类隐式持有外部类引用",
            explanation = "非静态内部类会通过编译器生成的 synthetic 字段持有外部类引用。" +
                    "如果内部类实例的生命周期比外部类更长，将导致泄漏。",
            category = Category.PERFORMANCE,
            priority = 6,
            severity = Severity.WARNING,
            implementation = Implementation(
                InnerClassLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )
    }

    override fun getApplicableUastTypes() = listOf(
        UClass::class.java,
        UCallExpression::class.java
    )

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return InnerClassVisitor(context)
    }

    // ── Visitor ──────────────────────────────────────────────────

    private inner class InnerClassVisitor(private val context: JavaContext) : UElementHandler() {

        // === 匿名内部类 ===
        override fun visitClass(node: UClass) {
            // 自身是 Android 组件，不检查
            if (BaseLeakDetector.isAndroidComponent(context, node)) return

            val outer = node.getContainingUClass() ?: return
            if (!BaseLeakDetector.isAndroidComponent(context, outer)) return

            when {
                node is UAnonymousClass -> {
                    context.report(
                        ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                        "匿名内部类隐式持有外部 ${outer.name} 引用。" +
                                "若被传递给长生命周期对象（Thread、Handler、集合等），" +
                                "将导致 ${outer.name} 无法回收。"
                    )
                }

                !node.isStatic && !isCompanionOrObject(node) -> {
                    context.report(
                        ISSUE_NON_STATIC_INNER, node, context.getNameLocation(node),
                        "非静态内部类隐式持有外部 ${outer.name} 引用。" +
                                "若内部类实例生命周期比 ${outer.name} 更长，将导致泄漏。" +
                                "考虑声明为 static class"
                    )
                }
            }
        }

        // === 单例持有 Activity Context ===
        override fun visitCallExpression(node: UCallExpression) {
            // 直接从 AST 取方法名（兼容 lint test 中 resolve() 可能返回 null）
            val methodName = node.methodName ?: return
            if (methodName !in SETTER_NAMES) return

            // 尝试解析 callee 类名（resolve 可能失败，故降级处理）
            val method = node.resolve()
            val calleeClass = method?.containingClass
            val calleeFqn = calleeClass?.qualifiedName ?: ""
            val calleeName = calleeClass?.name ?: ""

            // 是否是单例？
            if (!isLikelySingleton(calleeFqn) && !isLikelySingleton(calleeName)) return

            // 参数是否是 Context？
            val containingClass = node.getContainingUClass()
            val isInsideComponent = containingClass != null &&
                    BaseLeakDetector.isAndroidComponent(context, containingClass)

            val hasContextArg = node.valueArguments.any { arg ->
                val text = arg.asRenderString()
                text.contains("Context") || text.contains("context") ||
                        (isInsideComponent && text.trim() == "this")
            }
            if (hasContextArg) {
                context.report(
                    ISSUE_SINGLETON_CONTEXT, node, context.getLocation(node),
                    "单例 ${calleeName.ifEmpty { "?" }} 接收 Context 参数，" +
                            "如果传入的是 Activity Context 将导致泄漏。" +
                            "建议改为接收 ApplicationContext：context.applicationContext"
                )
            }
        }

        // ── helper ────────────────────────────────────────────────

        private val SETTER_NAMES = setOf(
            "setContext", "setActivity", "setListener",
            "setCallback", "register", "init", "initialize",
            "attach", "bind"
        )

        private fun isLikelySingleton(fqn: String): Boolean {
            val name = fqn.substringAfterLast('.')
            return name.contains("Singleton") ||
                    name.contains("Manager") ||
                    name.contains("Instance") ||
                    name.contains("Holder") ||
                    name.endsWith("s") // 如 Utils, Helpers
        }

        private fun isCompanionOrObject(node: UClass): Boolean {
            val name = node.name ?: return false
            return name == "Companion"
        }
    }
}
