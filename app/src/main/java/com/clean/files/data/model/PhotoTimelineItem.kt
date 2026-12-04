package com.clean.files.data.model

sealed class PhotoTimelineItem {
    data class DateHeader(val title: String, val count: Int, val itemIds: List<Long> = emptyList()) : PhotoTimelineItem()
    data class Photo(val fileItem: FileItem) : PhotoTimelineItem()
}
