package com.clean.files.data.model

import android.net.Uri

data class FileItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val path: String,
    val size: Long,
    val dateModified: Long,
    val mimeType: String,
    val isDirectory: Boolean = false,
    val durationMs: Long = 0L,
    val artist: String? = null,
    val album: String? = null,
    val category: FileCategory = FileCategory.OTHER,
    var albumArtUrl: String? = null
)
