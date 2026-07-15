package com.example.liteleakcanary.heap

import com.example.liteleakcanary.model.LeakInfo
import com.example.liteleakcanary.model.LeakTraceElementModel
import com.example.liteleakcanary.model.LeakTraceModel
import com.example.liteleakcanary.model.LeakTraceObjectModel
import com.example.liteleakcanary.model.LeakTraceReferenceModel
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
import shark.Leak
import shark.LeakTrace
import shark.LeakTraceObject
import shark.MetadataExtractor
import shark.OnAnalysisProgressListener
import java.io.File
import kotlin.math.ln
import kotlin.math.pow

class HeapDumpAnalyzer {

    /**
     * 一次性分析堆转储文件，找出所有泄漏对象，按 className 分组返回 LeakInfo 列表。
     * 相比逐个分析每个泄漏组件，避免了重复打开和解析 .hprof 文件的性能浪费。
     *
     * @param heapDumpFile 堆转储文件
     * @param watchedClassNames 被监控的类名列表，用于过滤和匹配泄漏结果
     * @return 每个泄漏类对应一个 LeakInfo（同类多个实例的泄漏链会合并）
     */
    suspend fun analyzeHeapDump(
        heapDumpFile: File,
        watchedClassNames: List<String>
    ): Result<List<LeakInfo>> = withContext(Dispatchers.IO) {
        try {
            val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)

            val analysisResult = heapDumpFile.openHeapGraph().use { heapGraph ->
                heapAnalyzer.analyze(
                    heapDumpFile = heapDumpFile,
                    graph = heapGraph,
                    leakingObjectFinder = LiteLeakingObjectFinder(),
                    referenceMatchers = AndroidReferenceMatchers.appDefaults,
                    computeRetainedHeapSize = true,
                    objectInspectors = AndroidObjectInspectors.appDefaults,
                    metadataExtractor = MetadataExtractor.NO_OP
                )
            }

            when (analysisResult) {
                is HeapAnalysisFailure -> {
                    return@withContext Result.failure(analysisResult.exception)
                }

                is HeapAnalysisSuccess -> {
                    val allLeaks = analysisResult.applicationLeaks + analysisResult.libraryLeaks

                    val leakInfoList = allLeaks.mapIndexedNotNull { index, leak ->

                        // 每个 Leak 取第一条 LeakTrace 对应的泄漏对象
                        val leakTrace = leak.leakTraces.firstOrNull() ?: return@mapIndexedNotNull null
                        val className = leakTrace.leakingObject.className

                        // 只保留 RefWatcher 正在 watch 的对象
                        if (watchedClassNames.none { watched ->
                                className == watched || className.endsWith(watched)
                            }) {
                            return@mapIndexedNotNull null
                        }

                        val leakTraces = leak.leakTraces.map { it.toString() }

                        val gcRoots = leak.leakTraces.map {
                            it.gcRootType.name
                        }

                        val firstTrace = leak.leakTraces.firstOrNull()

                        LeakInfo(
                            id = "${heapDumpFile.nameWithoutExtension}_$index",
                            timestamp = heapDumpFile.lastModified(),
                            className = className,
                            leakType = determineLeakType(className),
                            heapDumpFile = heapDumpFile,
                            leakTrace = leakTraces.joinToString("\n\n"),
                            gcRoots = gcRoots,
                            leakTraceModel = firstTrace?.toModel(),
                            description = buildString {
                                append("检测到内存泄漏：")
                                append(className)
                                append("\n\n=== 泄漏链 ===\n")

                                leakTraces.forEach {
                                    append(it)
                                    append("\n\n")
                                }
                            }
                        )
                    }

                    Result.success(leakInfoList)
                }
            }
        } catch (e: Exception) {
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

    private fun LeakTrace.toModel(): LeakTraceModel {
        return LeakTraceModel(
            gcRootType = gcRootType.description,
            elements = referencePath.mapIndexed { index, ref ->
                LeakTraceElementModel(
                    originObject = ref.originObject.toModel(),
                    reference = LeakTraceReferenceModel(
                        referenceType = ref.referenceType.name,
                        owningClassSimpleName = ref.owningClassSimpleName,
                        referenceDisplayName = ref.referenceDisplayName
                    ),
                    isSuspect = referencePathElementIsSuspect(index)
                )
            },
            leakingObject = leakingObject.toModel()
        )
    }

    private fun LeakTraceObject.toModel(): LeakTraceObjectModel {
        return LeakTraceObjectModel(
            className = className,
            typeName = type.name.lowercase(java.util.Locale.US),
            leakingStatus = leakingStatus.name,
            leakingStatusReason = leakingStatusReason,
            retainedHeapByteSize = retainedHeapByteSize?.let { humanReadableByteCount(it.toLong()) },
            retainedObjectCount = retainedObjectCount,
            labels = labels.toList()
        )
    }

    private fun humanReadableByteCount(bytes: Long): String {
        val unit = 1000
        if (bytes < unit) return "$bytes B"
        val exp = (ln(bytes.toDouble()) / ln(unit.toDouble())).toInt()
        val pre = "kMGTPE"[exp - 1]
        return String.format("%.1f %sB", bytes / unit.toDouble().pow(exp.toDouble()), pre)
    }

}