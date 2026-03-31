package com.example.liteleakcanary.model

import com.example.liteleakcanary.model.LeakType
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference

class WatchedWeakReference(
    val key: String,
    referent: Any,
    val className: String,
    val timestamp: Long,
    queue: ReferenceQueue<Any>,
    val leakType: LeakType = LeakType.OTHER
) : WeakReference<Any>(referent, queue)