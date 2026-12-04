package com.clean.files

import android.net.Uri
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.repository.FileRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class FileSortingTest {

    private fun createTestFile(
        id: Long,
        name: String,
        size: Long,
        dateModified: Long,
        mimeType: String = "application/octet-stream",
        isDirectory: Boolean = false
    ): FileItem {
        return FileItem(
            id = id,
            uri = Uri.EMPTY,
            name = name,
            path = "/storage/emulated/0/$name",
            size = size,
            dateModified = dateModified,
            mimeType = mimeType,
            isDirectory = isDirectory,
            category = FileCategory.OTHER
        )
    }

    @Test
    fun testSortByNameAscending() {
        val f1 = createTestFile(1, "Banana.txt", 100, 1000)
        val f2 = createTestFile(2, "Apple.txt", 200, 2000)
        val f3 = createTestFile(3, "Cherry.txt", 300, 3000)

        val files = listOf(f1, f2, f3)
        val sorted = files.sortedBy { it.name.lowercase() }

        assertEquals("Apple.txt", sorted[0].name)
        assertEquals("Banana.txt", sorted[1].name)
        assertEquals("Cherry.txt", sorted[2].name)
    }

    @Test
    fun testSortByNameDescending() {
        val f1 = createTestFile(1, "Banana.txt", 100, 1000)
        val f2 = createTestFile(2, "Apple.txt", 200, 2000)
        val f3 = createTestFile(3, "Cherry.txt", 300, 3000)

        val files = listOf(f1, f2, f3)
        val sorted = files.sortedByDescending { it.name.lowercase() }

        assertEquals("Cherry.txt", sorted[0].name)
        assertEquals("Banana.txt", sorted[1].name)
        assertEquals("Apple.txt", sorted[2].name)
    }

    @Test
    fun testSortBySizeAscending() {
        val f1 = createTestFile(1, "Medium.zip", 500, 1000)
        val f2 = createTestFile(2, "Small.zip", 50, 2000)
        val f3 = createTestFile(3, "Large.zip", 5000, 3000)

        val sorted = listOf(f1, f2, f3).sortedBy { it.size }

        assertEquals("Small.zip", sorted[0].name)
        assertEquals("Medium.zip", sorted[1].name)
        assertEquals("Large.zip", sorted[2].name)
    }

    @Test
    fun testSortBySizeDescending() {
        val f1 = createTestFile(1, "Medium.zip", 500, 1000)
        val f2 = createTestFile(2, "Small.zip", 50, 2000)
        val f3 = createTestFile(3, "Large.zip", 5000, 3000)

        val sorted = listOf(f1, f2, f3).sortedByDescending { it.size }

        assertEquals("Large.zip", sorted[0].name)
        assertEquals("Medium.zip", sorted[1].name)
        assertEquals("Small.zip", sorted[2].name)
    }

    @Test
    fun testSortByDateDescending() {
        val f1 = createTestFile(1, "Old.pdf", 100, 1000)
        val f2 = createTestFile(2, "Newest.pdf", 100, 5000)
        val f3 = createTestFile(3, "Medium.pdf", 100, 3000)

        val sorted = listOf(f1, f2, f3).sortedByDescending { it.dateModified }

        assertEquals("Newest.pdf", sorted[0].name)
        assertEquals("Medium.pdf", sorted[1].name)
        assertEquals("Old.pdf", sorted[2].name)
    }

    @Test
    fun testSortByTypeAscending() {
        val f1 = createTestFile(1, "Song.mp3", 100, 1000, "audio/mpeg")
        val f2 = createTestFile(2, "Document.pdf", 100, 2000, "application/pdf")
        val f3 = createTestFile(3, "Video.mp4", 100, 3000, "video/mp4")

        val sorted = listOf(f1, f2, f3).sortedBy { it.mimeType.lowercase() }

        assertEquals("Document.pdf", sorted[0].name)
        assertEquals("Song.mp3", sorted[1].name)
        assertEquals("Video.mp4", sorted[2].name)
    }
}
