package com.clean.files.data.model

data class StorageDrive(
    val id: String,
    val name: String,
    val path: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long = (totalBytes - freeBytes).coerceAtLeast(0),
    val usedPercent: Int = if (totalBytes > 0) (((totalBytes - freeBytes).toDouble() / totalBytes) * 100).toInt() else 0,
    val isRemovable: Boolean = false,
    val isAvailable: Boolean = true
)
