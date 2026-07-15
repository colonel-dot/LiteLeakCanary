package com.example.liteleakcanary.model

data class LeakTraceNode(
    val objectModel: LeakTraceObjectModel,
    val reference: LeakTraceReferenceModel?,
    val isSuspect: Boolean,
    val isLeakingObject: Boolean = false
)
