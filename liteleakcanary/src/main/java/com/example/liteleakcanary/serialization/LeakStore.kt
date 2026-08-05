package com.example.liteleakcanary.serialization

import android.content.Context
import android.util.Log
import com.example.liteleakcanary.model.LeakInfo
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

private const val TAG = "LeakStore"
private const val FILE_NAME = "leak_records.json"


object LeakStore {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val serializer = ListSerializer(LeakInfo.serializer())
    private val lock = Any()

    private fun storeFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun saveAll(context: Context, leakInfos: List<LeakInfo>): Int {
        if (leakInfos.isEmpty()) return getCount(context)
        synchronized(lock) {
            val current = readAllInternal(context).toMutableList()
            leakInfos.forEach { leak ->
                if (current.none { it.id == leak.id }) {
                    current.add(leak)
                }
            }
            writeAllInternal(context, current)
            return current.size
        }
    }

    fun save(context: Context, leakInfo: LeakInfo): Int =
        saveAll(context, listOf(leakInfo))

    fun getById(context: Context, id: String): LeakInfo? {
        synchronized(lock) {
            return readAllInternal(context).firstOrNull { it.id == id }
        }
    }

    fun getAll(context: Context): List<LeakInfo> {
        synchronized(lock) {
            return readAllInternal(context)
        }
    }

    fun getCount(context: Context): Int {
        synchronized(lock) {
            return readAllInternal(context).size
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            storeFile(context).delete()
        }
    }

    fun deleteById(context: Context, id: String): Boolean {
        synchronized(lock) {
            val current = readAllInternal(context).toMutableList()
            val removed = current.removeAll { it.id == id }
            if (removed) writeAllInternal(context, current)
            return removed
        }
    }

    fun deleteByIds(context: Context, ids: Set<String>): Int {
        synchronized(lock) {
            val current = readAllInternal(context).toMutableList()
            val before = current.size
            current.removeAll { it.id in ids }
            val deleted = before - current.size
            if (deleted > 0) writeAllInternal(context, current)
            return deleted
        }
    }

    private fun readAllInternal(context: Context): List<LeakInfo> {
        val file = storeFile(context)
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (e: Exception) {
            Log.w(TAG, "readAll: 解析泄漏记录失败: ${e.message}")
            emptyList()
        }
    }

    private fun writeAllInternal(context: Context, list: List<LeakInfo>) {
        try {
            storeFile(context).writeText(json.encodeToString(serializer, list))
        } catch (e: Exception) {
            Log.w(TAG, "writeAll: 写入泄漏记录失败: ${e.message}")
        }
    }
}
