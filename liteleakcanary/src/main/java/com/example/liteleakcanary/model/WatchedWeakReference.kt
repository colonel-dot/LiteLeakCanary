package com.example.liteleakcanary.model

import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference

class WatchedWeakReference(
    val key: String,
    referent: Any,
    val className: String,
    val timestamp: Long,
    queue: ReferenceQueue<Any>
) : WeakReference<Any>(referent, queue)