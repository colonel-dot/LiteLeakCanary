package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UVariable
import org.jetbrains.uast.getContainingUClass
import org.jetbrains.uast.util.isAssignment

/**
 * 检测静态字段持有生命周期组件导致的内存泄漏。
 *
 * 覆盖 demo 中的：
 * - MODE_STATIC   (companion var leakedActivity: LeakyActivity? = null)
 * - MODE_COLLECTION (companion val leakedActivities = mutableListOf<LeakyActivity>())
 *
 * 面试点：
 * - 使用 UAST 的字段访问语义而非简单正则匹配
 * - 区分字段声明和赋值——静态字段声明本身就是风险
 * - 检查集合泛型参数（List<Activity> / Map<String, View> 等）
 */
class StaticFieldLeakDetector : BaseLeakDetector() {

    companion object {
        val ISSUE: Issue = Issue.create(
            id = "StaticFieldLeak",
            briefDescription = "静态字段持有生命周期组件，可能导致内存泄漏",
            explanation = "静态字段（含 companion object 成员）的生命周期与进程一致。" +
                    "一旦持有 Activity、Fragment、View 等短生命周期对象，" +
                    "这些对象将永远无法被 GC 回收。",
            category = Category.PERFORMANCE,
            priority = 8,
            severity = Severity.WARNING,
            implementation = Implementation(
                StaticFieldLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )

        /**
         * 泄漏风险类型关键词（简单类名）。
         * 仅用于启发式字符串匹配，不依赖完整的 Psi 类型解析（lint 测试中可能不可用）。
         */
        private val LEAK_PRONE_KEYWORDS = listOf(
            "Activity", "Fragment", "Service", "View", "Context"
        )

        private val COLLECTION_WRAPPERS = setOf(
            "java.util.List",
            "java.util.ArrayList",
            "java.util.Set",
            "java.util.HashSet",
            "java.util.Map",
            "java.util.HashMap",
            "java.util.Collection",
            "kotlin.collections.MutableList",
            "kotlin.collections.List",
            "kotlin.collections.MutableSet",
            "kotlin.collections.Set",
            "kotlin.collections.MutableMap",
            "kotlin.collections.Map"
        )
    }

    override fun getApplicableUastTypes() = listOf(UClass::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return StaticFieldVisitor(context)
    }

    // ── Visitor ──────────────────────────────────────────────────

    private inner class StaticFieldVisitor(private val context: JavaContext) : UElementHandler() {

        override fun visitClass(node: UClass) {
            // 所有类都需要检查静态字段，包括 Android 组件自身
            // （例如 companion object 中持有的 Activity 引用）
            for (field in node.fields) {
                checkField(field, node)
            }
        }

        private fun checkField(field: UVariable, owner: UClass) {
            // 只关心静态字段（Java static / Kotlin companion object / top-level val）
            if (!field.isStatic && !isCompanionObjectMember(field, owner)) return

            val typeText = field.type.canonicalText

            // 1. 直接持有生命周期组件类型（按关键词匹配）
            for (keyword in LEAK_PRONE_KEYWORDS) {
                if (typeText.contains(keyword)) {
                    val fieldUast: org.jetbrains.uast.UElement = field
                    context.report(
                        ISSUE, fieldUast, context.getNameLocation(field),
                        "静态字段持有 $typeText（可能为生命周期组件），" +
                                "在进程结束前将无法被 GC 回收。考虑使用 WeakReference<T>"
                    )
                    return
                }
            }

            // 2. 持有集合类型，且泛型参数包含生命周期组件
            for (wrapper in COLLECTION_WRAPPERS) {
                if (typeText.startsWith(wrapper) || typeText.startsWith("MutableList") ||
                    typeText.startsWith("MutableSet") || typeText.startsWith("MutableMap")
                ) {
                    val genericArg = extractGenericArgument(typeText)
                    if (genericArg != null) {
                        for (keyword in LEAK_PRONE_KEYWORDS) {
                            if (genericArg.contains(keyword)) {
                                val fieldUast2: org.jetbrains.uast.UElement = field
                                context.report(
                                    ISSUE, fieldUast2, context.getNameLocation(field),
                                    "静态集合持有可能的生命周期组件引用（$genericArg），" +
                                            "清空此集合前组件将无法被 GC 回收。"
                                )
                                return
                            }
                        }
                    }
                    break
                }
            }
        }

        // ── helper ────────────────────────────────────────────────

        private fun isCompanionObjectMember(field: UVariable, owner: UClass): Boolean {
            return owner.name == "Companion"
        }

        private fun extractGenericArgument(typeText: String): String? {
            val start = typeText.indexOf('<')
            val end = typeText.lastIndexOf('>')
            if (start == -1 || end == -1 || start >= end) return null
            return typeText.substring(start + 1, end).trim()
        }
    }
}
