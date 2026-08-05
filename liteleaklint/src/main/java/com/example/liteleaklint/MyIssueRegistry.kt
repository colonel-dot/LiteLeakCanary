package com.example.liteleaklint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.detector.api.CURRENT_API
import com.android.tools.lint.detector.api.Issue

class MyIssueRegistry : IssueRegistry() {

    override val issues: List<Issue>
        get() = listOf(
            // Handler 泄漏 — 静态/非静态 Handler 及其延时消息
            HandlerLeakDetector.ISSUE,

            // 静态字段泄漏 — companion object / static field 持有 Activity/Fragment/View
            StaticFieldLeakDetector.ISSUE,

            // 匿名内部类泄漏 — 隐式持有外部 Activity 引用
            InnerClassLeakDetector.ISSUE_ANONYMOUS_LEAK,

            // 单例持有 Context — setContext(this) 模式
            SingletonContextLeakDetector.ISSUE,

            // 非静态内部类泄漏
            InnerClassLeakDetector.ISSUE_NON_STATIC_INNER
        )

    override val api: Int
        get() = CURRENT_API
}
