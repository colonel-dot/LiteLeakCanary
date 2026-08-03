package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UAnonymousClass
import org.jetbrains.uast.UClass
import org.jetbrains.uast.getContainingUClass

/**
 * 检测匿名内部类/非静态内部类/Lambda 导致的隐式外部引用泄漏。
 *
 * 覆盖 demo 中的：
 * - MODE_INNER_CLASS (Runnable { this@LeakyActivity... } → 隐式持有外部引用)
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
        UClass::class.java
    )

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return InnerClassVisitor(context)
    }

    // ── Visitor ──────────────────────────────────────────────────

    private inner class InnerClassVisitor(
        private val context: JavaContext
    ) : UElementHandler() {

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

        private fun isCompanionOrObject(node: UClass): Boolean {
            val name = node.name ?: return false
            return name == "Companion"
        }
    }
}
