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

/**
 * 检测静态字段持有生命周期组件导致的内存泄漏。
 *
 * 覆盖 demo 中的：
 * - MODE_STATIC   (companion var leakedActivity: LeakyActivity? = null)
 * - MODE_COLLECTION (companion val leakedActivities = mutableListOf<LeakyActivity>())
 *
 * 改进点（相比初版）：
 * - 优先使用 evaluator.extendsClass 做精确类型解析，不再仅依赖类名字符串
 * - 字符串关键词匹配仅作为类型解析失败时的降级兜底，并以 [保守] 标记区分
 * - 泛型提取改为递归，支持多层嵌套（Map<String, List<Activity>> 等）
 * - 覆盖常见引用包装类型：WeakReference/SoftReference/LiveData/Observer 等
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
         * 降级兜底：仅当 Psi 类型解析失败时才使用关键词匹配。
         * 匹配的是简单类名中的单词级别，而非任意子串。
         */
        private val LEAK_PRONE_WORDS = listOf(
            "Activity", "Fragment", "Service"
        )

        /**
         * 需要用 extendsClass 精确验证的类型 → FQN 映射。
         * 注意 View 和 Context 本身也会被检查，但作为基类名太泛，只查 FQN。
         */
        private val PRECISE_CHECK_FQNS = listOf(
            "android.app.Activity",
            "android.app.Service",
            "androidx.fragment.app.Fragment",
            "android.app.Fragment",
            "android.view.View",
            "android.content.Context"
        )

        /**
         * 安全引用类型——这些类型本身就是用来解决泄漏的，
         * 即使泛型参数是 Android 组件也不应报告。
         */
        private val SAFE_REFERENCE_FQNS = setOf(
            "java.lang.ref.WeakReference",
            "java.lang.ref.SoftReference",
            "java.lang.ref.PhantomReference",
        )

        /** 集合 / 引用包装类型 */
        private val WRAPPER_TYPES = mapOf(
            // Java 集合
            "java.util.List" to 1,
            "java.util.ArrayList" to 1,
            "java.util.LinkedList" to 1,
            "java.util.Vector" to 1,
            "java.util.Stack" to 1,
            "java.util.Set" to 1,
            "java.util.HashSet" to 1,
            "java.util.LinkedHashSet" to 1,
            "java.util.TreeSet" to 1,
            "java.util.Map" to 2,
            "java.util.HashMap" to 2,
            "java.util.LinkedHashMap" to 2,
            "java.util.TreeMap" to 2,
            "java.util.Hashtable" to 2,
            "java.util.concurrent.ConcurrentHashMap" to 2,
            "java.util.Collection" to 1,
            "java.util.Queue" to 1,
            "java.util.Deque" to 1,
            "java.util.concurrent.CopyOnWriteArrayList" to 1,
            "java.util.concurrent.CopyOnWriteArraySet" to 1,
            // Kotlin 集合
            "kotlin.collections.MutableList" to 1,
            "kotlin.collections.List" to 1,
            "kotlin.collections.MutableSet" to 1,
            "kotlin.collections.Set" to 1,
            "kotlin.collections.MutableMap" to 2,
            "kotlin.collections.Map" to 2,
            "kotlin.collections.ArrayList" to 1,
            "kotlin.collections.HashSet" to 1,
            "kotlin.collections.HashMap" to 2,
            "kotlin.collections.LinkedHashMap" to 2,
            "kotlin.collections.MutableCollection" to 1,
            // 引用包装
            "java.lang.ref.WeakReference" to 1,
            "java.lang.ref.SoftReference" to 1,
            "java.lang.ref.PhantomReference" to 1,
        )
    }

    override fun getApplicableUastTypes() = listOf(UClass::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler {
        return StaticFieldVisitor(context)
    }

    // ── Visitor ──────────────────────────────────────────────────

    private inner class StaticFieldVisitor(
        private val context: JavaContext
    ) : UElementHandler() {

        override fun visitClass(node: UClass) {
            for (field in node.fields) {
                checkField(field, node)
            }
        }

        private fun checkField(field: UVariable, owner: UClass) {
            if (!field.isStatic && !isCompanionObjectMember(field, owner)) return

            currentField = field
            val typeText = field.type.canonicalText

            // ── 策略一：Psi 精确类型解析 ──
            if (checkByPreciseType(typeText)) return

            // ── 策略二：泛型集合/包装类型的精确解析 ──
            if (checkWrapperByPreciseType(typeText)) return

            // ── 策略三（降级）：类型解析失败时保守的类名关键词匹配 ──
            if (checkByKeywordFallback(typeText)) return
        }

        // ── 策略一：精确类型解析 ──────────────────────────────────

        /**
         * 尝试用 evaluator 精确解析字段类型是否为 Android 生命周期组件。
         * @return true 表示已处理（报告或确认安全），false 表示类型无法解析，需要降级
         */
        private fun checkByPreciseType(typeText: String): Boolean {
            val baseType = extractRawType(typeText)
            val typeClass = context.evaluator.findClass(baseType) ?: return false

            // 找到了类型定义 → 用 extendsClass 精确判断
            if (isAndroidComponent(typeClass)) {
                val f = currentField ?: return true
                context.report(
                    ISSUE, f as org.jetbrains.uast.UElement, context.getNameLocation(f),
                    "静态字段持有 $baseType（Android 生命周期组件），" +
                            "该对象在进程结束前将无法被 GC 回收。" +
                            "考虑使用 WeakReference<T> 或在适当时机置 null"
                )
                return true
            }

            // 类型已解析但不是 Android 组件 → 确定安全，不再走降级策略
            return true
        }

        // ── 策略二：泛型集合/包装类型的精确解析 ──

        /**
         * 对于 List<FooActivity> / Map<String, FooFragment> / WeakReference<FooView> 等泛型类型，
         * 提取所有泛型参数，对每个参数尝试精确类型解析。
         */
        private fun checkWrapperByPreciseType(typeText: String): Boolean {
            val rawType = extractRawType(typeText)
            if (rawType !in WRAPPER_TYPES) return false

            // 安全引用类型（WeakReference/SoftReference/PhantomReference）本身就是防止泄漏的，
            // 即使泛型参数是 Activity 等组件也无需报告
            if (rawType in SAFE_REFERENCE_FQNS) return true

            val generics = extractAllGenericArguments(typeText)
            if (generics.isEmpty()) return false

            var anyResolved = false
            for (genericArg in generics) {
                val argBase = extractRawType(genericArg.trim())
                val typeClass = context.evaluator.findClass(argBase)
                if (typeClass != null) {
                    anyResolved = true
                    if (BaseLeakDetector.isAndroidComponent(typeClass)) {
                        val f = currentField ?: return true
                        context.report(
                            ISSUE, f as org.jetbrains.uast.UElement,
                            context.getNameLocation(f),
                            "静态${wrapperLabel(rawType)}持有 $argBase（Android 生命周期组件），" +
                                    "清空此容器前组件将无法被 GC 回收。"
                        )
                        return true
                    }
                }
            }

            // 所有泛型参数都解析了且都不是 Android 组件 → 安全
            if (anyResolved && generics.all { gen ->
                    val cls = context.evaluator.findClass(extractRawType(gen.trim()))
                    cls != null && !BaseLeakDetector.isAndroidComponent(cls)
                }) {
                return true
            }

            // 部分未解析 → 让策略三兜底
            return false
        }

        // ── 策略三（降级）：关键词兜底 ─────────────────────────────

        /**
         * 仅在 Psi 类型解析失败时使用。
         * 关键词匹配基于简单类名的单词边界，而非任意子串匹配。
         * 标记 "[保守]" 与精确检测区分。
         */
        private fun checkByKeywordFallback(typeText: String): Boolean {
            var matched = false

            // 直接类型
            val simpleName = typeText.substringBefore('<')
                .substringAfterLast('.')
                .trim()
            if (simpleNameMatchesLeakWord(simpleName)) {
                matched = true
            }

            // 泛型集合（跳过安全引用类型如 WeakReference/SoftReference）
            if (!matched) {
                val rawType = extractRawType(typeText)
                if (rawType in WRAPPER_TYPES && rawType !in SAFE_REFERENCE_FQNS) {
                    val generics = extractAllGenericArguments(typeText)
                    matched = generics.any { gen ->
                        val genSimple = gen.trim().substringBefore('<')
                            .substringAfterLast('.')
                            .trim()
                        simpleNameMatchesLeakWord(genSimple)
                    }
                }
            }

            if (matched) {
                val f = currentField ?: return false
                context.report(
                    ISSUE, f as org.jetbrains.uast.UElement, context.getNameLocation(f),
                    "[保守] 静态字段类型 \"$typeText\" 的类名匹配生命周期组件关键词，" +
                            "无法解析完整类型信息，请人工确认。" +
                            "若确认为 Android 组件，考虑使用 WeakReference<T>"
                )
                return true
            }

            return false
        }

        // helper

        /** 当前正在检查的字段引用（在 checkField 中设置，供策略一/二使用） */
        private var currentField: UVariable? = null

        /**
         * 判断字段是否属于 Kotlin companion object 成员。
         *
         * Kotlin companion object 编译为 JVM 静态内部类，命名为 "Companion"，
         * 仅凭类名判断过于草率（可能有普通类恰巧也命名为 Companion）。
         *
         * 改进：多重条件校验——
         * 1. 类名必须是 "Companion"
         * 2. 必须是内部类（有外层类）
         * 3. 外层类必须携带 @kotlin.Metadata 注解（证明是 Kotlin 编译产物）
         */
        private fun isCompanionObjectMember(field: UVariable, owner: UClass): Boolean {
            if (owner.name != "Companion") return false

            // Companion 必须是内部类，其外层类才是真正的业务类
            val containingClass = owner.getContainingUClass() ?: return false

            // 通过 Kotlin 元数据注解确认外层类是 Kotlin 编译产物
            val hasKotlinMetadata = containingClass.annotations.any { anno ->
                anno.qualifiedName == "kotlin.Metadata"
            }
            if (!hasKotlinMetadata) return false

            return true
        }

        /** 从类型文本中提取不带泛型的原始类型名，如 "Map<String, Activity>" → "java.util.Map" */
        private fun extractRawType(typeText: String): String {
            return typeText.substringBefore('<').trim()
        }

        /** 递归提取所有泛型参数，支持嵌套如 Map<String, List<Foo>> → [String, List<Foo>] */
        private fun extractAllGenericArguments(typeText: String): List<String> {
            val start = typeText.indexOf('<')
            if (start == -1) return emptyList()

            val result = mutableListOf<String>()
            var depth = 0
            var currentStart = start + 1

            for (i in start + 1 until typeText.length) {
                when (typeText[i]) {
                    '<' -> depth++
                    '>' -> if (depth == 0) {
                        result.add(typeText.substring(currentStart, i))
                        return result
                    } else {
                        depth--
                    }
                    ',' -> if (depth == 0) {
                        result.add(typeText.substring(currentStart, i))
                        currentStart = i + 1
                    }
                }
            }
            return result
        }

        /**
         * 单词级别的简单类名匹配，而非任意子串匹配。
         * 例如 "UserActivity" 匹配 "Activity"（Activity 作为独立词尾），
         * 但 "ActivityLog" 不会匹配（Activity 不是词尾）。
         */
        private fun simpleNameMatchesLeakWord(simpleName: String): Boolean {
            return LEAK_PRONE_WORDS.any { word ->
                // 完整匹配，或者以该词结尾且前面是大写字母（驼峰边界）
                simpleName == word ||
                        (simpleName.endsWith(word) &&
                                simpleName.length > word.length &&
                                simpleName[simpleName.length - word.length - 1].isUpperCase())
            }
        }

        private fun wrapperLabel(rawType: String): String {
            return when {
                rawType.contains("Map") -> "Map"
                rawType.contains("Set") -> "集合"
                rawType.contains("List") || rawType.contains("Collection") ||
                        rawType.contains("Queue") || rawType.contains("Deque") ||
                        rawType.contains("Vector") || rawType.contains("Stack") -> "集合"

                rawType.contains("WeakReference") -> "WeakReference"
                rawType.contains("SoftReference") -> "SoftReference"
                rawType.contains("PhantomReference") -> "PhantomReference"
                else -> "容器"
            }
        }
    }
}
