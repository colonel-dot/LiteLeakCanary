package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UAnonymousClass
import org.jetbrains.uast.UBinaryExpression
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UField
import org.jetbrains.uast.UObjectLiteralExpression
import org.jetbrains.uast.UReturnExpression
import org.jetbrains.uast.UVariable
import org.jetbrains.uast.getContainingUClass
import org.jetbrains.uast.getParentOfType
import org.jetbrains.uast.util.isAssignment
import org.jetbrains.uast.util.isConstructorCall

private sealed class EscapeVerdict {
    data class Dangerous(val targetName: String) : EscapeVerdict()
    data class Covered(val by: String) : EscapeVerdict()
    object Safe : EscapeVerdict()
    object FieldAssignment : EscapeVerdict()
    object MethodReturn : EscapeVerdict()
    object Unknown : EscapeVerdict()
}

class InnerClassLeakDetector : BaseLeakDetector() {

    companion object {
        val ISSUE_ANONYMOUS_LEAK: Issue = Issue.create(
            id = "AnonymousClassLeak",
            briefDescription = "匿名内部类/Lambda 可能隐式持有外部 Activity/Fragment 引用",
            explanation = "Java/Kotlin 的匿名内部类会隐式持有外部类的引用。" +
                    "如果传递给长生命周期对象（Thread、ExecutorService等），将导致外部组件泄漏。",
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
            explanation = "非静态内部类包含隐式外部类引用，若实例生命周期长于外部类将导致泄漏。",
            category = Category.PERFORMANCE,
            priority = 6,
            severity = Severity.WARNING,
            implementation = Implementation(
                InnerClassLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )

        private val DANGEROUS_THREAD_TARGETS: Map<String, Set<String>> = mapOf(
            "java.lang.Thread" to setOf("<init>"),
            "java.util.concurrent.Executor" to setOf("execute"),
            "java.util.concurrent.ExecutorService" to setOf("submit", "invokeAll", "invokeAny"),
            "java.util.concurrent.ScheduledExecutorService" to setOf(
                "schedule", "scheduleAtFixedRate", "scheduleWithFixedDelay"
            ),
            "java.util.Timer" to setOf("schedule", "scheduleAtFixedRate")
        )

        private val SAFE_VIEW_LISTENERS: Set<String> = setOf(
            "setOnClickListener", "setOnLongClickListener", "setOnTouchListener",
            "setOnKeyListener", "setOnFocusChangeListener", "addTextChangedListener",
            "addOnLayoutChangeListener", "addOnAttachStateChangeListener"
        )

        private val HANDLER_METHODS: Set<String> = setOf(
            "post", "postDelayed", "sendMessage", "sendMessageDelayed", "postAtTime"
        )

        private const val HANDLER_FQN = "android.os.Handler"
        private const val VIEW_FQN = "android.view.View"

        private val SINGLETON_SETTER_NAMES: Set<String> = setOf(
            "setContext", "setListener", "setCallback", "setActivity",
            "addListener", "addObserver", "register", "addCallback",
            "setDelegate", "inject", "hold", "store", "cache", "bind"
        )
    }

    override fun getApplicableUastTypes() = listOf(UClass::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return InnerClassVisitor(context)
    }

    private inner class InnerClassVisitor(
        private val context: JavaContext
    ) : UElementHandler() {

        override fun visitClass(node: UClass) {
            if (BaseLeakDetector.isAndroidComponent(context, node)) return

            // 递归查找包含链中是否存在 Android 组件
            val outerComponent = findOuterAndroidComponent(node) ?: return

            when {
                node is UAnonymousClass -> {
                    when (val verdict = analyzeEscapeUast(node)) {
                        is EscapeVerdict.Dangerous -> {
                            context.report(
                                ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                                "匿名内部类传递给 ${verdict.targetName}，隐式持有外部 ${outerComponent.name} 引用，可能引发内存泄漏。"
                            )
                        }
                        is EscapeVerdict.MethodReturn -> {
                            context.report(
                                ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                                "匿名内部类从方法返回，隐式持有外部 ${outerComponent.name} 引用。"
                            )
                        }
                        is EscapeVerdict.FieldAssignment -> {
                            context.report(
                                ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                                "匿名内部类赋值给字段，隐式持有外部 ${outerComponent.name} 引用。"
                            )
                        }
                        else -> { /* Safe / Covered / Unknown */ }
                    }
                }

                !node.isStatic && !isCompanionOrObject(node) -> {
                    context.report(
                        ISSUE_NON_STATIC_INNER, node, context.getNameLocation(node),
                        "非静态内部类隐式持有外部 ${outerComponent.name} 引用，建议考虑声明为 static class。"
                    )
                }
            }
        }

        /** 向上遍历 Class 链，寻找任意一层 Android 组件 */
        private fun findOuterAndroidComponent(node: UClass): UClass? {
            var curr: UClass? = node.getContainingUClass()
            while (curr != null) {
                if (BaseLeakDetector.isAndroidComponent(context, curr)) {
                    return curr
                }
                curr = curr.getContainingUClass()
            }
            return null
        }

        /**
         * 基于 UAST 的逃逸分析（同时完美支持 Java 与 Kotlin）
         */
        private fun analyzeEscapeUast(node: UAnonymousClass): EscapeVerdict {
            // UAnonymousClass 的父级在 Kotlin/Java 中通常是 UObjectLiteralExpression 或直接是消费节点
            val objectLiteral = node.uastParent as? UObjectLiteralExpression
            val targetExpr: UElement = objectLiteral ?: node

            // 沿着 uastParent 查找消费方
            val consumer = targetExpr.uastParent ?: return EscapeVerdict.Unknown

            return when (consumer) {
                // 作为函数/构造方法调用的参数传入
                is UCallExpression -> classifyUastCall(consumer)

                // 从方法返回 return object : Runnable ...
                is UReturnExpression -> EscapeVerdict.MethodReturn

                // 赋值语句 field = object : Runnable ...
                is UBinaryExpression -> {
                    if (consumer.isAssignment()) {
                        val leftRef = consumer.leftOperand as? org.jetbrains.uast.UReferenceExpression
                        val resolved = leftRef?.resolve()

                        if (resolved is PsiField) {
                            // 1. 如果是 static 字段，必然导致泄漏 -> 危险
                            if (resolved.hasModifierProperty(com.intellij.psi.PsiModifier.STATIC)) {
                                return EscapeVerdict.Dangerous("静态字段 ${resolved.name}")
                            }

                            // 2. 判断该字段所在的类，是否就是当前的 Android 组件本身
                            val fieldContainingClass = resolved.containingClass
                            val outerComponent = findOuterAndroidComponent(node)

                            if (fieldContainingClass != null && outerComponent != null) {
                                // 如果字段属于 Activity/Fragment 自身，生命周期一致 -> 安全
                                if (fieldContainingClass.isEquivalentTo(outerComponent.javaPsi)) {
                                    return EscapeVerdict.Safe
                                }
                            }

                            // 3. 赋值给了其他长生命周期类/宿主对象的字段 -> 视为逃逸
                            return EscapeVerdict.FieldAssignment
                        } else {
                            EscapeVerdict.Safe
                        }
                    } else EscapeVerdict.Unknown
                }


                // 变量声明 val r = object : Runnable ... / Field 声明
                is UVariable -> {
                    if (consumer is UField) EscapeVerdict.FieldAssignment else EscapeVerdict.Safe
                }

                else -> EscapeVerdict.Unknown
            }
        }

        private fun classifyUastCall(call: UCallExpression): EscapeVerdict {
            val method = call.resolve() ?: return EscapeVerdict.Unknown
            val methodName = method.name
            val containingClass = method.containingClass

            // 1. Kotlin 标准库方法 (let, apply, run 等) -> 安全
            if (context.evaluator.isMemberInClass(method, "kotlin.StandardKt") ||
                context.evaluator.isMemberInClass(method, "kotlin.collections.CollectionsKt")
            ) {
                return EscapeVerdict.Safe
            }

            // 2. View 监听器 -> 安全
            if (methodName in SAFE_VIEW_LISTENERS &&
                context.evaluator.isMemberInSubClassOf(method, VIEW_FQN, true)
            ) {
                return EscapeVerdict.Safe
            }

            // 3. Handler -> 已覆盖
            if (methodName in HANDLER_METHODS &&
                context.evaluator.isMemberInSubClassOf(method, HANDLER_FQN, true)
            ) {
                return EscapeVerdict.Covered("HandlerLeakDetector")
            }

            // 4. 单例 Setter -> 已覆盖
            if (isSingletonSetter(method)) {
                return EscapeVerdict.Covered("SingletonContextLeakDetector")
            }

            // 5. 危险线程 / 线程池
            for ((dangerFqn, dangerousMethods) in DANGEROUS_THREAD_TARGETS) {
                if (context.evaluator.isMemberInSubClassOf(method, dangerFqn, true)) {
                    if (call.isConstructorCall() && "<init>" in dangerousMethods) {
                        return EscapeVerdict.Dangerous("${containingClass?.name}()")
                    }
                    if (methodName in dangerousMethods) {
                        return EscapeVerdict.Dangerous("${containingClass?.name}.$methodName()")
                    }
                }
            }

            return EscapeVerdict.Unknown
        }

        private fun isSingletonSetter(method: PsiMethod): Boolean {
            if (method.name !in SINGLETON_SETTER_NAMES) return false
            val psiClass = method.containingClass ?: return false
            val className = psiClass.name ?: return false

            if (psiClass.findFieldByName("INSTANCE", true)?.hasModifierProperty(com.intellij.psi.PsiModifier.STATIC) == true) return true
            if (psiClass.isEnum) return true

            return className.contains("Singleton") || className.contains("Manager") || className.endsWith("Holder")
        }

        private fun isCompanionOrObject(node: UClass): Boolean {
            return node.name == "Companion" || node.isFinal && node.fields.any { it.name == "INSTANCE" }
        }
    }
}