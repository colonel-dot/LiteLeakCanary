package com.example.liteleakcanary.model

import kotlinx.serialization.Serializable
import java.io.File

data class LeakInfo(val id: String,
                    val timestamp: Long,
                    val className: String,
                    //val leakType: LeakType,
                    //@Serializable(with = FileSerializer::class) val heapDumpFile: File,
                    //val leakTrace: LeakTrace? = null,
                    val detectedPattern: String? = null,
                    val gcRoots: List<String> = emptyList(),
                    val description: String = "")
