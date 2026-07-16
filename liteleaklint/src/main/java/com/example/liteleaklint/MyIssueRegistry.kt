package com.example.liteleaklint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.detector.api.CURRENT_API
import com.android.tools.lint.detector.api.Issue

/**
 * Lint 规则注册中心。
 *
 * AGP 会通过 META-INF/services + AndroidManifest.xml 中的 service 声明
 * 自动发现并加载本 Registry，消费者项目无需额外配置。
 *
 * 面试点：IssueRegistry 是 Lint 框架的 SPI 入口，这里是规则系统的大门。
 */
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
            InnerClassLeakDetector.ISSUE_SINGLETON_CONTEXT,

            // 非静态内部类泄漏
            InnerClassLeakDetector.ISSUE_NON_STATIC_INNER
        )

    override val api: Int
        get() = CURRENT_API
}
