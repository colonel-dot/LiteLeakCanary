package com.example.liteleaklint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.detector.api.Issue

class MyIssueRegistry() : IssueRegistry() {

    override val issues: List<Issue>
        get() = listOf(
            HandlerLeakDetector.ISSUE
        )

    override val api: Int
        get() = com.android.tools.lint.detector.api.CURRENT_API

}