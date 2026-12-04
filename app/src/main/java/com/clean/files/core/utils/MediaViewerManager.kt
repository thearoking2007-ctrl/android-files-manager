package com.clean.files.core.utils

import com.clean.files.data.model.FileItem

/**
 * Singleton holder for active media viewing sessions (Photos & Videos).
 * Bypasses Android's 1MB Binder transaction limit when passing large photo/video
 * lists to ImageViewerActivity and VideoPlayerActivity.
 */
object MediaViewerManager {
    var photoList: List<FileItem> = emptyList()
    var currentPhotoIndex: Int = 0

    var videoList: List<FileItem> = emptyList()
    var currentVideoIndex: Int = 0

    fun getNextPhoto(): FileItem? {
        if (photoList.isEmpty()) return null
        if (currentPhotoIndex < photoList.size - 1) {
            currentPhotoIndex++
            return photoList[currentPhotoIndex]
        }
        return null
    }

    fun getPreviousPhoto(): FileItem? {
        if (photoList.isEmpty()) return null
        if (currentPhotoIndex > 0) {
            currentPhotoIndex--
            return photoList[currentPhotoIndex]
        }
        return null
    }

    fun getNextVideo(): FileItem? {
        if (videoList.isEmpty()) return null
        if (currentVideoIndex < videoList.size - 1) {
            currentVideoIndex++
            return videoList[currentVideoIndex]
        }
        return null
    }

    fun getPreviousVideo(): FileItem? {
        if (videoList.isEmpty()) return null
        if (currentVideoIndex > 0) {
            currentVideoIndex--
            return videoList[currentVideoIndex]
        }
        return null
    }
}
