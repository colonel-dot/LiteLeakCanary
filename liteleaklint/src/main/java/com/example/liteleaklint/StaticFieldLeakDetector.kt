package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiType
import com.intellij.psi.util.PsiUtil
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UVariable
import org.jetbrains.uast.getContainingUClass


class StaticFieldLeakDetector : BaseLeakDetector() {

    companion object {
        val ISSUE: Issue = Issue.create(
            id = "StaticFieldLeak",
            briefDescription = "静态字段或单例持有生命周期组件，可能导致内存泄漏",
            explanation = "静态字段的生命周期与进程一致。" +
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

        private val LEAK_PRONE_WORDS = listOf("Activity", "Fragment", "Service", "View", "Context")

        /** 排除 Application： Application 静态持有是安全且常见的做法 */
        private const val APPLICATION_FQN = "android.app.Application"

        /** 安全引用类型，即使泛型参数是 Component 也无需报错 */
        private val SAFE_REFERENCE_FQNS = setOf(
            "java.lang.ref.WeakReference",
            "java.lang.ref.SoftReference",
            "java.lang.ref.PhantomReference"
        )

        /** 常见容器/包装类型 FQN */
        private val WRAPPER_FQNS = setOf(
            "java.util.Collection", "java.util.List", "java.util.Set", "java.util.Map",
            "java.util.ArrayList", "java.util.LinkedList", "java.util.HashSet", "java.util.HashMap",
            "java.util.concurrent.ConcurrentHashMap", "java.util.concurrent.CopyOnWriteArrayList",
            "kotlin.collections.Collection", "kotlin.collections.List", "kotlin.collections.Set",
            "kotlin.collections.Map", "kotlin.collections.MutableList", "kotlin.collections.MutableSet",
            "kotlin.collections.MutableMap"
        )
    }

    override fun getApplicableUastTypes() = listOf(UClass::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return StaticFieldVisitor(context)
    }

    private inner class StaticFieldVisitor(
        private val context: JavaContext
    ) : UElementHandler() {

        override fun visitClass(node: UClass) {
            val isKotlinObject = isKotlinObjectDefinition(node)
            for (field in node.fields) {
                checkField(field, node, isKotlinObject)
            }
        }

        private fun checkField(field: UVariable, owner: UClass, isKotlinObject: Boolean) {
            // 覆盖：Java static 字段、Kotlin companion object 字段、Kotlin object 单例字段
            val isStaticOrSingleton = field.isStatic ||
                    isCompanionObjectMember(field, owner) ||
                    isKotlinObject

            if (!isStaticOrSingleton) return

            val psiType = field.type

            // ── 优先执行策略一：容器与安全包装类型分析 ──
            if (checkContainerOrWrapper(field, psiType)) return

            // ── 策略二：Psi 精确类型解析（直接持有的组件） ──
            if (checkByPreciseType(field, psiType)) return

        }

        /**
         * 检查是否为容器/安全引用包装类型
         */
        private fun checkContainerOrWrapper(field: UVariable, psiType: PsiType): Boolean {
            val rawClass = PsiUtil.resolveClassInClassTypeOnly(psiType) ?: return false
            val qualifiedName = rawClass.qualifiedName ?: return false

            // 1. 如果是 WeakReference 等安全引用，直接判定安全，忽略其泛型
            if (SAFE_REFERENCE_FQNS.any { context.evaluator.inheritsFrom(rawClass, it, false) }) {
                return true
            }

            // 2. 如果是集合/容器类，提取泛型参数递归判断
            val isContainer = WRAPPER_FQNS.any { context.evaluator.inheritsFrom(rawClass, it, false) }
            if (isContainer && psiType is PsiClassType) {
                val genericTypes = extractAllGenericTypes(psiType)
                for (genType in genericTypes) {
                    val genClass = PsiUtil.resolveClassInClassTypeOnly(genType)
                    if (genClass != null) {
                        if (isLeakyAndroidComponent(genClass)) {
                            context.report(
                                ISSUE, field as UElement, context.getNameLocation(field),
                                "静态容器持有 `${genClass.name}`（Android 生命周期组件），" +
                                        "清空此容器前组件将无法被 GC 回收。"
                            )
                            return true
                        }
                    } else {
                        // 泛型参数类型未解析成功，走关键词兜底
                        if (checkNameByKeywords(genType.canonicalText)) {
                            context.report(
                                ISSUE, field as UElement, context.getNameLocation(field),
                                "[保守] 静态容器的泛型类型 `${genType.canonicalText}` 匹配生命周期组件关键词，" +
                                        "请人工确认是否存在泄漏隐患。"
                            )
                            return true
                        }
                    }
                }
                return true // 已经作为容器处理完（无论安全与否），无需再走普通类型判断
            }

            return false
        }

        /**
         * 直接类型精确检查
         */
        private fun checkByPreciseType(field: UVariable, psiType: PsiType): Boolean {
            val psiClass = PsiUtil.resolveClassInClassTypeOnly(psiType) ?: return false

            if (isLeakyAndroidComponent(psiClass)) {
                context.report(
                    ISSUE, field as UElement, context.getNameLocation(field),
                    "静态字段持有 `${psiClass.name}`（Android 生命周期组件），" +
                            "该对象在进程结束前将无法被 GC 回收。" +
                            "考虑使用 WeakReference<T> 或在适当时机置 null。"
                )
                return true
            }

            // 类型已成功解析且不是 Android 组件
            return true
        }


        // ── Helper 工具函数 ──────────────────────────────────────────

        /**
         * 判断是否为会引发泄漏的 Android 组件 (排除 Application)
         */
        private fun isLeakyAndroidComponent(psiClass: PsiClass): Boolean {
            // Application 静态持有是安全的
            if (context.evaluator.inheritsFrom(psiClass, APPLICATION_FQN, false)) {
                return false
            }
            // 继承自项目基类的 BaseLeakDetector.isAndroidComponent 校验
            return isAndroidComponent(psiClass)
        }

        /**
         * 深度递归提取 PsiClassType 中所有的泛型参数 (支持 Map<String, List<Activity>> 结构)
         */
        private fun extractAllGenericTypes(type: PsiClassType): List<PsiType> {
            val result = mutableListOf<PsiType>()
            val parameters = type.parameters
            for (param in parameters) {
                result.add(param)
                if (param is PsiClassType && param.hasParameters()) {
                    result.addAll(extractAllGenericTypes(param))
                }
            }
            return result
        }

        /**
         * 判断是否为 Kotlin `object` 单例类 (排除 Companion)
         */
        private fun isKotlinObjectDefinition(uClass: UClass): Boolean {
            if (uClass.name == "Companion") return false
            return uClass.annotations.any { it.qualifiedName == "kotlin.Metadata" } &&
                    uClass.fields.any { it.name == "INSTANCE" && it.isStatic }
        }

        /**
         * 判断是否为 Kotlin companion object 成员
         */
        private fun isCompanionObjectMember(field: UVariable, owner: UClass): Boolean {
            if (owner.name != "Companion") return false
            val containingClass = owner.getContainingUClass() ?: return false
            return containingClass.annotations.any { it.qualifiedName == "kotlin.Metadata" }
        }

        /**
         * 基于词尾/驼峰边界的关键词匹配
         */
        private fun checkNameByKeywords(typeText: String): Boolean {
            val simpleName = typeText.substringBefore('<')
                .substringAfterLast('.')
                .replace("?", "")
                .trim()

            return LEAK_PRONE_WORDS.any { word ->
                when {
                    simpleName == word -> true
                    simpleName.endsWith(word) && simpleName.length > word.length -> {
                        // 修正后的驼峰前缀字符检查
                        val charBefore = simpleName[simpleName.length - word.length - 1]
                        charBefore.isUpperCase() || charBefore == '_'
                    }
                    else -> false
                }
            }
        }
    }
}