package com.example.liteleakcanary.heap

import com.example.liteleakcanary.model.LeakInfo
import com.example.liteleakcanary.model.LeakType
import com.example.liteleakcanary.shark.LiteLeakingObjectFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import shark.AndroidObjectInspectors
import shark.AndroidReferenceMatchers
import shark.HeapAnalysisFailure
import shark.HeapAnalysisSuccess
import shark.HeapAnalyzer
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.KeyedWeakReferenceFinder
import shark.MetadataExtractor
import shark.OnAnalysisProgressListener
import java.io.File

class HeapDumpAnalyzer {

    suspend fun analyzeHeapDump(
        heapDumpFile: File,
        watchedClassName: String
    ) : Result<LeakInfo> = withContext(Dispatchers.IO) {
        try {
            //不监听分析进度
            val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)

            val analysisResult = heapDumpFile.openHeapGraph().use { heapGraph ->
                heapAnalyzer.analyze(
                    heapDumpFile = heapDumpFile,
                    graph = heapGraph,
                    leakingObjectFinder = LiteLeakingObjectFinder(), //可能泄露的对象，判断怎么漏的，找到引用链
                    referenceMatchers = AndroidReferenceMatchers.appDefaults, //忽略加泄露
                    computeRetainedHeapSize = true, //计算retained size，即可以释放的内存
                    objectInspectors = AndroidObjectInspectors.appDefaults, //根据对象状态判断是否泄漏
                    metadataExtractor = MetadataExtractor.NO_OP //提取额外信息
                )
            }

            val leakTraces = mutableListOf<String>()
            val gcRoots = mutableListOf<String>()

            when(analysisResult) {
                is HeapAnalysisSuccess -> {
                    //找到所有泄漏
                    val allLeaks = analysisResult.applicationLeaks + analysisResult.libraryLeaks
                    allLeaks.forEach { leak ->
                        leak.leakTraces.forEach { trace ->
                            leakTraces.add(trace.toString())
                            gcRoots.add(trace.gcRootType.name)
                        }
                    }
                }
                is HeapAnalysisFailure -> {
                    return@withContext Result.failure(analysisResult.exception)
                }
            }

            val leakInfo = LeakInfo(
                id = heapDumpFile.nameWithoutExtension,
                timestamp = heapDumpFile.lastModified(),
                className = watchedClassName,
                leakType = determineLeakType(watchedClassName),
                heapDumpFile = heapDumpFile,
                leakTrace = leakTraces.joinToString("\n\n"),
                gcRoots = gcRoots,
                description = buildString {
                    append("检测到内存泄漏：$watchedClassName\n\n")
                    append("=== 泄漏链 ===\n")
                    leakTraces.forEach {
                        append(it).append("\n\n")
                    }
                }
            )

            Result.success(leakInfo)

        }
        catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun determineLeakType(className: String): LeakType {
        return when {
            className.contains("Activity") -> LeakType.ACTIVITY
            className.contains("Service") -> LeakType.SERVICE
            className.contains("Fragment") -> LeakType.FRAGMENT
            className.contains("View") || className.contains("Layout") -> LeakType.VIEW
            else -> LeakType.OTHER
        }
    }

}