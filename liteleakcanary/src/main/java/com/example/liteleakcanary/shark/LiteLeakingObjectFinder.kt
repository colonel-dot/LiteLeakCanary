package com.example.liteleakcanary.shark

import shark.HeapGraph
import shark.LeakingObjectFinder

class LiteLeakingObjectFinder : LeakingObjectFinder {

    override fun findLeakingObjectIds(graph: HeapGraph): Set<Long> {
        //
        val watchedRefClass = graph.findClassByName("com.example.liteleakcanary.model.WatchedWeakReference")
            ?: return emptySet()

        return watchedRefClass.instances
            .asSequence()
            // 拿到 Reference 父类的 referent 字段
            .mapNotNull { refInstance ->
                // 从父类 Reference 中取 referent
                refInstance["java.lang.ref.Reference", "referent"]?.valueAsInstance
            }
            // referent != null等价泄漏
            .filter { referent -> referent != null }
            // 返回泄漏对象ID
            .map { it.objectId }
            .toSet()
    }
}