package com.clean.files.data.model

sealed class VideoTimelineItem {
    data class DateHeader(val title: String, val count: Int, val itemIds: List<Long> = emptyList()) : VideoTimelineItem()
    data class Video(val fileItem: FileItem) : VideoTimelineItem()
}
