package com.clean.files.data.model

import android.net.Uri

data class MediaFolder(
    val id: String,
    val name: String,
    val path: String,
    val itemCount: Int,
    val totalSizeBytes: Long,
    val coverUri: Uri? = null,
    val isVideo: Boolean = false
)
