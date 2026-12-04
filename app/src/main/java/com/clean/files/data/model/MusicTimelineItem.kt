package com.clean.files.data.model

sealed class MusicTimelineItem {
    data class DateHeader(val title: String, val count: Int, val itemIds: List<Long> = emptyList()) : MusicTimelineItem()
    data class SectionHeader(
        val title: String,
        val subtitle: String? = null,
        val count: Int = 0,
        val sectionItems: List<FileItem> = emptyList()
    ) : MusicTimelineItem()
    data class Track(val fileItem: FileItem, val sectionTitle: String? = null) : MusicTimelineItem()
}
