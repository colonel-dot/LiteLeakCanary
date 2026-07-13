package com.example.liteleaklint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UAnonymousClass
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.getContainingUClass



private const val TAG = "HandlerLeakDetector"



const val ISSUE_ID = "HandlerLeak"

const val ISSUE_DESCRIPTION = "Handler可能导致内存泄漏"

const val ISSUE_EXPLANATION = "Handler持有外部类引用，可能导致内存泄漏。建议使用静态内部类或弱引用来避免泄漏。"



class HandlerLeakDetector : Detector(), Detector.UastScanner {

    companion object {

        private const val HANDLER = "android.os.Handler"

        val ISSUE = Issue.create(
            id = "HandlerLeak",

            briefDescription = "Handler可能导致内存泄漏",

            explanation = "非静态Handler或Callback可能持有外部类引用，导致内存泄漏",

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
        UCallExpression::class.java,
        UAnonymousClass::class.java

    )

    override fun createUastHandler(context: JavaContext): UElementHandler {

        return object : UElementHandler() {

            override fun visitClass(node: UClass) {

                if (!context.evaluator.extendsClass(node, HANDLER, false)) return
                val isAnonymous = node is UAnonymousClass

                val outer = node.getContainingUClass() ?: return


                if (!isAndroidComponent(context, outer)) return

                if (node.isStatic) return
                context.report(
                    ISSUE,
                    node,
                    context.getNameLocation(node),
                    "非静态 Handler 可能持有 ${outer.name} 引用导致内存泄漏"

                )

            }

            override fun visitCallExpression(node: UCallExpression) {

                val method = node.resolve() ?: return

                if (method.isConstructor &&
                    method.containingClass?.qualifiedName == "android.os.Handler"

                ) {
                    context.report(
                        ISSUE,
                        node,
                        context.getLocation(node),
                        "直接实例化 Handler 可能导致内存泄漏，建议使用静态内部类或弱引用"

                    )
                }

                val name = method.name

                if ((name == "postDelayed" || name == "sendMessageDelayed") &&
                    context.evaluator.isMemberInSubClassOf(method, "android.os.Handler", true)

                ) {
                    context.report(
                        ISSUE,
                        node,
                        context.getLocation(node),
                        "使用 $name 可能导致内存泄漏，注意在onDestroy中移除消息或使用弱引用"
                    )
                }
            }
        }
    }

    private fun isAndroidComponent(context: JavaContext, clazz: UClass): Boolean {

        val evaluator = context.evaluator
        return evaluator.extendsClass(clazz, "android.app.Activity", true) ||
                evaluator.extendsClass(clazz, "androidx.fragment.app.Fragment", true) ||
                evaluator.extendsClass(clazz, "android.view.View", true)

    }


    private fun capturesOuterReference(lambda: ULambdaExpression): Boolean {
        val text = lambda.asRenderString()
        return text.contains("this") || text.contains("@")

    }

}