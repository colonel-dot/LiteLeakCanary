package com.example.liteleakcanary.model

import kotlinx.serialization.Serializable

@Serializable
data class LeakTraceModel(
    val gcRootType: String,
    val elements: List<LeakTraceElementModel>,
    val leakingObject: LeakTraceObjectModel
)

@Serializable
data class LeakTraceElementModel(
    val originObject: LeakTraceObjectModel,
    val reference: LeakTraceReferenceModel?,
    val isSuspect: Boolean
)

@Serializable
data class LeakTraceObjectModel(
    val className: String,
    val typeName: String,
    val leakingStatus: String,
    val leakingStatusReason: String,
    val retainedHeapByteSize: String?,
    val retainedObjectCount: Int?,
    val labels: List<String>
)

@Serializable
data class LeakTraceReferenceModel(
    val referenceType: String,
    val owningClassSimpleName: String,
    val referenceDisplayName: String
)
