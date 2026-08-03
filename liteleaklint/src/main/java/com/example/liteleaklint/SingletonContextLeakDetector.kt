package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.getContainingUClass

/**
 * 检测单例持有 Activity Context 导致的内存泄漏。
 *
 * 覆盖 demo 中的 MODE_SINGLETON（setContext(this) → Context 泄漏到单例）。
 *
 * 检测策略：
 * - 单例判定分两层：结构证据（Kotlin object / Java enum / 私有构造+getInstance）+ 命名启发式降级
 * - 区分 ApplicationContext（安全）与 Activity Context（危险），
 *   对 getApplicationContext() / context.applicationContext 不再误报
 * - 所有降级/启发式报告均以 [保守] 标记区分
 */
class SingletonContextLeakDetector : BaseLeakDetector() {

    companion object {
        /** 单例判定结果 */
        enum class SingletonVerdict {
            /** 结构证据确凿：Kotlin object / Java enum / 私有构造+getInstance */
            YES_STRUCTURAL,
            /** 命名启发式推测：类名符合单例命名惯例 */
            YES_HEURISTIC,
            /** 确定为非单例 */
            NO
        }

        /** Context 参数类型判定 */
        enum class ContextVerdict {
            /** 明确是 Activity Context → 危险 */
            ACTIVITY_CONTEXT,
            /** 明确是 Application Context → 安全 */
            APPLICATION_CONTEXT,
            /** 不确定是什么 Context → 保守报告 */
            UNCERTAIN_CONTEXT,
            /** 参数不涉及 Context */
            NOT_CONTEXT
        }

        val ISSUE: Issue = Issue.create(
            id = "SingletonContextLeak",
            briefDescription = "单例持有 Activity Context 而非 Application Context",
            explanation = "单例（object / static class）的生命周期与进程一致。" +
                    "若误将 Activity 的 Context 传入单例（而非 ApplicationContext），" +
                    "Activity 将不会被释放。",
            category = Category.PERFORMANCE,
            priority = 8,
            severity = Severity.ERROR,
            implementation = Implementation(
                SingletonContextLeakDetector::class.java,
                Scope.JAVA_FILE_SCOPE
            )
        )
    }

    override fun getApplicableUastTypes() = listOf(
        UCallExpression::class.java
    )

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return SingletonContextVisitor(context)
    }

    // ── Visitor ──────────────────────────────────────────────────

    private inner class SingletonContextVisitor(
        private val context: JavaContext
    ) : UElementHandler() {

        override fun visitCallExpression(node: UCallExpression) {
            val methodName = node.methodName ?: return
            if (methodName !in SETTER_NAMES) return

            // 尝试解析 callee
            val method = node.resolve()
            val calleePsiClass = method?.containingClass
            val calleeFqn = calleePsiClass?.qualifiedName ?: ""
            val calleeName = calleePsiClass?.name ?: ""

            // ── 阶段 1：判断目标是否是单例 ──
            val singletonCheck = assessSingleton(calleePsiClass, calleeFqn, calleeName)
            if (singletonCheck == SingletonVerdict.NO) return

            // ── 阶段 2：判断参数是否为 Activity Context ──
            val contextCheck = assessContextArg(node)
            if (contextCheck == ContextVerdict.NOT_CONTEXT) return
            if (contextCheck == ContextVerdict.APPLICATION_CONTEXT) return // 安全用法

            // ── 阶段 3：报告 ──
            val (prefix, severity) = when {
                singletonCheck == SingletonVerdict.YES_STRUCTURAL &&
                    contextCheck == ContextVerdict.ACTIVITY_CONTEXT -> "" to "严格"
                else -> "[保守] " to "启发式"
            }

            context.report(
                ISSUE, node, context.getLocation(node),
                "${prefix}单例 ${calleeName.ifEmpty { "?" }} 通过 $methodName() 接收了" +
                        "${contextArgDescription(contextCheck)}，" +
                        "该引用将阻止 Activity 被 GC。" +
                        "建议改用 ApplicationContext：context.applicationContext" +
                        if (singletonCheck != SingletonVerdict.YES_STRUCTURAL)
                            "（$severity 判断：无法解析单例结构，请人工确认）"
                        else ""
            )
        }

        // ── 单例判断模型 ──────────────────────────────────────

        /**
         * 三层判断：
         * 1. 结构证据（psiClass 可用时）→ YES_STRUCTURAL
         * 2. 命名启发式（psiClass 不可用时的降级）→ YES_HEURISTIC
         * 3. 都不满足 → NO
         */
        private fun assessSingleton(
            psiClass: com.intellij.psi.PsiClass?,
            fqn: String,
            simpleName: String
        ): SingletonVerdict {
            // 第一层：结构证据
            if (psiClass != null && fqn.isNotEmpty()) {
                // Kotlin object → 字节码中有 INSTANCE 静态字段
                if (psiClass.findFieldByName("INSTANCE", true)
                        ?.hasModifierProperty(com.intellij.psi.PsiModifier.STATIC) == true
                ) {
                    return SingletonVerdict.YES_STRUCTURAL
                }

                // Java enum
                if (psiClass.isEnum) {
                    return SingletonVerdict.YES_STRUCTURAL
                }

                // 私有构造 + 静态 getInstance/get/instance 方法
                val allConstructorsPrivate = psiClass.constructors.all {
                    it.hasModifierProperty(com.intellij.psi.PsiModifier.PRIVATE)
                }
                val hasStaticFactory = psiClass.methods.any { m ->
                    m.hasModifierProperty(com.intellij.psi.PsiModifier.STATIC) &&
                            m.name in setOf("getInstance", "get", "instance") &&
                            m.parameterList.parametersCount == 0
                }
                if (allConstructorsPrivate && hasStaticFactory && psiClass.constructors.isNotEmpty()) {
                    return SingletonVerdict.YES_STRUCTURAL
                }
            }

            // 第二层：命名启发式（比初版收紧：去掉了 endsWith("s")）
            return if (isLikelySingletonByName(simpleName)) {
                SingletonVerdict.YES_HEURISTIC
            } else {
                SingletonVerdict.NO
            }
        }

        /**
         * 命名启发式：仅匹配语义明确的词，不做泛化的 endsWith("s")。
         * 尽可能降低假阳性——命名不像单例的宁可漏报。
         */
        private fun isLikelySingletonByName(name: String): Boolean {
            if (name.isEmpty()) return false
            return name.contains("Singleton") ||
                    name.contains("Manager") ||
                    name.endsWith("Holder") ||
                    name == "Instance" ||
                    (name.contains("Repository") && !name.startsWith("No")) ||
                    // object 表达式生成的类名包含 $Companion（Kotlin companion object）
                    name == "Companion"
        }

        // ── Context 参数判断模型 ──────────────────────────────

        /**
         * 分析方法调用的第一个 Context 类型参数，判断是 Activity Context 还是 Application Context。
         *
         * 安全（APPLICATION_CONTEXT）：
         *   - context.applicationContext
         *   - getApplicationContext()
         *   - applicationContext 变量
         *
         * 危险（ACTIVITY_CONTEXT）：
         *   - this（且外部类是 Activity/Fragment/View）
         *   - getContext() / getActivity() / requireContext() 等在组件内部调用
         *   - baseContext
         */
        private fun assessContextArg(node: UCallExpression): ContextVerdict {
            val containingClass = node.getContainingUClass()
            val isInsideComponent = containingClass != null &&
                    BaseLeakDetector.isAndroidComponent(context, containingClass)

            // 检查每个参数
            for (arg in node.valueArguments) {
                val text = arg.asRenderString().trim()

                // ── 明确安全 ──
                if (text.endsWith(".applicationContext") ||
                    text.contains("getApplicationContext()") ||
                    text == "applicationContext"
                ) {
                    return ContextVerdict.APPLICATION_CONTEXT
                }

                // ── 明确危险 ──
                // this 在 Android 组件内部
                if (text == "this" && isInsideComponent) {
                    return ContextVerdict.ACTIVITY_CONTEXT
                }

                // getContext() / requireContext() / getActivity() 在组件内
                if (isInsideComponent && (
                            text == "context" || text == "requireContext()" ||
                                    text == "getContext()" || text == "getActivity()" ||
                                    text == "this.activity" || text == "requireActivity()"
                            )
                ) {
                    return ContextVerdict.ACTIVITY_CONTEXT
                }

                // baseContext → 通常是 Activity 的 base context
                if (text == "baseContext" && isInsideComponent) {
                    return ContextVerdict.ACTIVITY_CONTEXT
                }

                // ── 不确定但有 Context 关键字 ──
                if (text.contains("Context") || text.contains("context")) {
                    // 检查是否是明确的应用级 Context 变量
                    val isLikelyAppContext = text.contains("application", ignoreCase = true)
                    if (isLikelyAppContext) {
                        return ContextVerdict.APPLICATION_CONTEXT
                    }
                    return ContextVerdict.UNCERTAIN_CONTEXT
                }

                // this 但不在组件内 → 无法确定
                if (text == "this") {
                    return ContextVerdict.UNCERTAIN_CONTEXT
                }
            }

            return ContextVerdict.NOT_CONTEXT
        }

        private fun contextArgDescription(verdict: ContextVerdict): String = when (verdict) {
            ContextVerdict.ACTIVITY_CONTEXT -> "Activity Context"
            ContextVerdict.UNCERTAIN_CONTEXT -> "疑似 Activity Context"
            else -> "Context"
        }

        // ── helper ────────────────────────────────────────────

        /** 方法名：暗示"存储/持有引用"而非"临时使用" */
        private val SETTER_NAMES = setOf(
            // Context 注入
            "setContext", "setActivity", "setApplication",
            // 监听器/回调注册
            "setListener", "setCallback", "addListener", "addObserver",
            "setViewListener", "setEventListener",
            // 委托/依赖注入
            "setDelegate", "inject",
            // 生命周期绑定
            "register", "unregister", "init", "initialize",
            "attach", "bind", "connect",
            // 显式持有
            "hold", "keep", "store", "cache", "setRef"
        )
    }
}
