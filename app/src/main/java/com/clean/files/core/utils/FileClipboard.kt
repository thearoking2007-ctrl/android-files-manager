package com.clean.files.core.utils

import com.clean.files.data.model.FileItem

/**
 * Global singleton managing Cut / Copy clipboard state across file manager screens.
 */
object FileClipboard {

    enum class Mode {
        CUT,
        COPY
    }

    var mode: Mode? = null
        private set

    private val items = mutableListOf<FileItem>()

    fun setClipboard(fileItems: List<FileItem>, clipboardMode: Mode) {
        synchronized(items) {
            items.clear()
            items.addAll(fileItems)
            mode = clipboardMode
        }
    }

    fun getItems(): List<FileItem> {
        synchronized(items) {
            return items.toList()
        }
    }

    fun hasItems(): Boolean {
        synchronized(items) {
            return items.isNotEmpty()
        }
    }

    fun count(): Int {
        synchronized(items) {
            return items.size
        }
    }

    fun clear() {
        synchronized(items) {
            items.clear()
            mode = null
        }
    }
}
