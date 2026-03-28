package com.example.liteleakcanary.heap

import android.os.Debug
import android.util.Log
import com.example.liteleakcanary.config.LeakConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.cert.Extension
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.math.E

private const val TAG = "HeapDumper"

class HeapDumper(private val config: LeakConfig) {

    suspend fun dumpHeap(): Result<File> {
        try {
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).format(Date())
            val heapDumpFile = File(config.heapDumpDirectory, timestamp)
            Debug.dumpHprofData(heapDumpFile.absolutePath)
            return Result.success(heapDumpFile)
        }
        catch (e: Exception) {
            Log.d(TAG, "dumpHeap:堆转储失败了 ")
            return Result.failure(e)
        }
    }

    suspend fun cleanupOldDumps() = withContext(Dispatchers.IO) {
        try {
            val dumpFiles = config.heapDumpDirectory.listFiles()
                ?.filter { it.extension == "hprof" }
                ?.sortedByDescending { it.lastModified() } //获取最新修改时间
                ?: emptyList()
            if (dumpFiles.size > config.maxHeapDumpFiles) {
                dumpFiles.drop(config.maxHeapDumpFiles).forEach { it.delete() }
            }
        }
        catch (e : Exception) {
            Log.d(TAG, "cleanupOldDumps: 清理对缓存文件失败 $e")
        }
    }

    fun getAllHeapDumps(): List<File> {
        return config.heapDumpDirectory.listFiles()
            ?.filter { it.extension == "hprof" }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

}