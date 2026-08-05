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
 * 检测匿名内部类/非静态内部类导致的隐式外部引用泄漏。
 *
 * 覆盖 demo 中的 MODE_INNER_CLASS。
 *
 * 改进点（相比初版）：
 * - 匿名内部类不再无条件报：加入逃逸分析，沿 UAST parent 链向上查找消费方，
 *   仅当传递给 Thread/ExecutorService/Timer 等真正长生命周期对象时才报告
 * - 跳过已有检测器覆盖的模式（Handler → HandlerLeakDetector、
 *   单例 setter → SingletonContextLeakDetector、静态字段 → StaticFieldLeakDetector）
 * - Kotlin 作用域函数、集合操作、View 生命周期绑定监听器等安全模式不再误报
 */

// ── 逃逸分析结果 ──────────────────────────────────────────────────

private sealed class EscapeVerdict {
    /** 传递给已知长生命周期目标 → 报告 */
    data class Dangerous(val targetName: String) : EscapeVerdict()
    /** 已有其他检测器覆盖 → 跳过 */
    data class Covered(val by: String) : EscapeVerdict()
    /** 安全用法（局部变量、scope function、collection op 等）→ 跳过 */
    object Safe : EscapeVerdict()
    /** 赋值给字段 → 报告 */
    object FieldAssignment : EscapeVerdict()
    /** 从方法返回 → 报告 */
    object MethodReturn : EscapeVerdict()
    /** 无法确定 → 跳过（宁可漏报，不可误报） */
    object Unknown : EscapeVerdict()
}

// ──────────────────────────────────────────────────────────────────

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

        // ── 逃逸分析分类常量 ──────────────────────────────────────

        /** 构造函数 / 方法：传递给这些目标 = 长生命周期 → 危险 */
        private val DANGEROUS_THREAD_TARGETS: Map<String, Set<String>> = mapOf(
            "java.lang.Thread" to setOf("<init>"),
            "java.util.concurrent.Executor" to setOf("execute"),
            "java.util.concurrent.ExecutorService" to setOf(
                "submit", "invokeAll", "invokeAny"
            ),
            "java.util.concurrent.ScheduledExecutorService" to setOf(
                "schedule", "scheduleAtFixedRate", "scheduleWithFixedDelay"
            ),
            "java.util.Timer" to setOf("schedule", "scheduleAtFixedRate"),
        )

        /** 安全方法：这些方法不长期持有引用 → 跳过 */
        private val SAFE_METHOD_NAMES: Set<String> = setOf(
            // Kotlin scope functions（仅转换，不持有）
            "let", "also", "apply", "run", "with", "takeIf", "takeUnless",
            // 集合操作（临时迭代，不持有）
            "map", "filter", "forEach", "flatMap", "fold", "reduce", "groupBy",
            "partition", "sortedBy", "distinctBy", "associateBy", "mapNotNull",
            "filterNotNull", "count", "any", "all", "none", "first", "firstOrNull",
            "single", "singleOrNull", "find", "filterIndexed", "forEachIndexed",
            "mapIndexed", "onEach", "joinToString",
            // View 生命周期绑定监听器（View 与 Activity 同生命周期）
            "setOnClickListener", "setOnLongClickListener", "setOnTouchListener",
            "setOnKeyListener", "setOnFocusChangeListener",
            "setOnEditorActionListener", "setOnScrollListener",
            "setOnItemClickListener", "setOnItemSelectedListener",
            "setOnMenuItemClickListener", "setOnDragListener",
            "setOnHoverListener", "setOnGenericMotionListener",
            "addOnLayoutChangeListener", "addTextChangedListener",
            "setOnCheckedChangeListener", "setOnSeekBarChangeListener",
            "setOnPageChangeListener", "setOnApplyWindowInsetsListener",
            "addOnAttachStateChangeListener",
            // Lifecycle-aware / 短生命周期
            "observe", "runOnUiThread",
            "addOnSuccessListener", "addOnFailureListener", "addOnCompleteListener",
        )

        /** Handler 相关方法：HandlerLeakDetector 已覆盖 */
        private val HANDLER_METHODS: Set<String> = setOf(
            "post", "postDelayed", "sendMessage", "sendMessageDelayed",
            "postAtTime", "sendMessageAtTime",
        )

        private const val HANDLER_FQN = "android.os.Handler"
        private const val VIEW_FQN = "android.view.View"

        /** 单例 setter 模式：SingletonContextLeakDetector 已覆盖 */
        private val SINGLETON_SETTER_NAMES: Set<String> = setOf(
            "setContext", "setListener", "setCallback", "setActivity",
            "addListener", "addObserver", "register", "addCallback",
            "setDelegate", "inject", "hold", "store", "cache",
            "setRef", "bind", "attach", "connect",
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
            // 自身是 Android 组件 → 不检查
            if (BaseLeakDetector.isAndroidComponent(context, node)) return

            val outer = node.getContainingUClass() ?: return
            if (!BaseLeakDetector.isAndroidComponent(context, outer)) return

            when {
                // ── 匿名内部类：需要逃逸分析 ──
                node is UAnonymousClass -> {
                    when (val verdict = analyzeEscape(node)) {
                        is EscapeVerdict.Dangerous -> {
                            context.report(
                                ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                                "匿名内部类传递给 ${verdict.targetName}，" +
                                        "隐式持有外部 ${outer.name} 引用，" +
                                        "${verdict.targetName} 生命周期可能比 ${outer.name} 更长，将导致泄漏。"
                            )
                        }

                        is EscapeVerdict.MethodReturn -> {
                            context.report(
                                ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                                "匿名内部类从方法返回，隐式持有外部 ${outer.name} 引用。" +
                                        "调用方可存储该引用，导致 ${outer.name} 无法回收。"
                            )
                        }

                        is EscapeVerdict.FieldAssignment -> {
                            context.report(
                                ISSUE_ANONYMOUS_LEAK, node, context.getNameLocation(node),
                                "匿名内部类赋值给字段，隐式持有外部 ${outer.name} 引用。" +
                                        "若该字段所在对象生命周期比 ${outer.name} 更长，将导致泄漏。"
                            )
                        }

                        // 安全 / 已有覆盖 / 不确定 → 不报
                        is EscapeVerdict.Safe,
                        is EscapeVerdict.Covered,
                        EscapeVerdict.Unknown -> { /* skip */ }
                    }
                }

                // ── 非静态内部类：声明本身即为风险 ──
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

        // ── 逃逸分析核心 ──────────────────────────────────────────

        /**
         * 沿 PSI parent 链向上查找匿名类的消费方式。
         *
         * PSI 树结构比 UAST 更稳定，直接映射 Java 源码：
         * - 匿名类 → PsiAnonymousClass → PsiNewExpression
         * - 然后看 PsiNewExpression 的父节点判断消费方式
         */
        private fun analyzeEscape(node: UAnonymousClass): EscapeVerdict {
            // Step 1: 拿到 PSI 匿名类 → 其 parent 是 PsiNewExpression
            val psi = node.sourcePsi ?: return EscapeVerdict.Unknown
            val newExpr = psi.parent ?: return EscapeVerdict.Unknown
            // PsiNewExpression 的父节点是消费方
            val consumer = newExpr.parent ?: return EscapeVerdict.Unknown

            return classifyPsiConsumer(consumer)
        }

        /** 基于 PSI 的消费方分类 */
        private fun classifyPsiConsumer(
            consumer: com.intellij.psi.PsiElement
        ): EscapeVerdict {
            return when (consumer) {
                // ── 作为方法/构造函数参数：new Thread(anon) / handler.post(anon) ──
                is com.intellij.psi.PsiExpressionList -> {
                    val call = consumer.parent
                    when (call) {
                        is com.intellij.psi.PsiNewExpression ->
                            classifyPsiConstructor(call)
                        is com.intellij.psi.PsiMethodCallExpression ->
                            classifyPsiMethodCall(call)
                        else -> EscapeVerdict.Unknown
                    }
                }

                // ── return new Runnable() {...} ──
                is com.intellij.psi.PsiReturnStatement ->
                    EscapeVerdict.MethodReturn

                // ── field = new Runnable() {...} ──
                is com.intellij.psi.PsiAssignmentExpression -> {
                    val lhs = consumer.lExpression
                    if (lhs is com.intellij.psi.PsiReferenceExpression &&
                        lhs.resolve() is com.intellij.psi.PsiField
                    ) {
                        EscapeVerdict.FieldAssignment
                    } else {
                        EscapeVerdict.Safe
                    }
                }

                // ── Runnable r = new Runnable() {...} （声明） ──
                is com.intellij.psi.PsiVariable -> {
                    if (consumer is com.intellij.psi.PsiField)
                        EscapeVerdict.FieldAssignment
                    else
                        EscapeVerdict.Safe
                }

                // ── 无法确定 ──
                else -> EscapeVerdict.Unknown
            }
        }

        /** 通过 PSI 判断构造函数调用目标 */
        private fun classifyPsiConstructor(
            newExpr: com.intellij.psi.PsiNewExpression
        ): EscapeVerdict {
            val classRef = newExpr.classReference ?: return EscapeVerdict.Unknown
            val fqn = classRef.qualifiedName ?: ""

            for ((dangerFqn, _) in DANGEROUS_THREAD_TARGETS) {
                if (fqn == dangerFqn && DANGEROUS_THREAD_TARGETS[dangerFqn]?.contains("<init>") == true) {
                    val label = fqn.substringAfterLast('.')
                    return EscapeVerdict.Dangerous("$label()")
                }
            }

            // Handler constructor → 已有覆盖
            if (fqn == HANDLER_FQN) {
                return EscapeVerdict.Covered("HandlerLeakDetector")
            }

            return EscapeVerdict.Unknown
        }

        /** 通过 PSI 判断方法调用目标 */
        private fun classifyPsiMethodCall(
            call: com.intellij.psi.PsiMethodCallExpression
        ): EscapeVerdict {
            val method = call.resolveMethod() ?: return EscapeVerdict.Unknown
            val methodName = method.name
            val classFqn = method.containingClass?.qualifiedName ?: ""

            // ── 安全方法 ──
            if (methodName in SAFE_METHOD_NAMES) return EscapeVerdict.Safe

            // ── Handler/View → 已有覆盖 ──
            if (methodName in HANDLER_METHODS &&
                (context.evaluator.isMemberInSubClassOf(method, HANDLER_FQN, true) ||
                        context.evaluator.isMemberInSubClassOf(method, VIEW_FQN, true))
            ) {
                return EscapeVerdict.Covered("HandlerLeakDetector")
            }

            // ── 单例 setter → 已有覆盖 ──
            if (isSingletonSetter(method)) {
                return EscapeVerdict.Covered("SingletonContextLeakDetector")
            }

            // ── 线程/定时器方法 ──
            for ((dangerFqn, dangerousMethods) in DANGEROUS_THREAD_TARGETS) {
                if (methodName in dangerousMethods) {
                    if (context.evaluator.isMemberInSubClassOf(method, dangerFqn, true)) {
                        val label = classFqn.substringAfterLast('.')
                        return EscapeVerdict.Dangerous("$label.$methodName()")
                    }
                }
            }

            return EscapeVerdict.Unknown
        }

        /**
         * 判断方法是否属于"单例存储引用"模式。
         * 结合方法名（setter/register 类）和类名（Singleton/Manager/Holder 等）判断。
         */
        private fun isSingletonSetter(method: com.intellij.psi.PsiMethod): Boolean {
            if (method.name !in SINGLETON_SETTER_NAMES) return false

            val psiClass = method.containingClass ?: return false
            val className = psiClass.name ?: return false

            // 结构证据：Kotlin object（有 INSTANCE 字段）或 Java enum
            if (psiClass.findFieldByName("INSTANCE", true)
                    ?.hasModifierProperty(com.intellij.psi.PsiModifier.STATIC) == true
            ) return true
            if (psiClass.isEnum) return true

            // 命名启发式
            return className.contains("Singleton") ||
                    className.contains("Manager") ||
                    className.endsWith("Holder") ||
                    className == "Companion"
        }

        // ── helper ────────────────────────────────────────────────

        private fun isCompanionOrObject(node: UClass): Boolean {
            val name = node.name ?: return false
            return name == "Companion"
        }
    }
}
