package com.example.liteleakcanary.model

import java.lang.ref.WeakReference

data class WatchedReference(
    val key: String,
    val weakReference: WeakReference<Any>,
    val className: String,
    val timestamp: Long
)