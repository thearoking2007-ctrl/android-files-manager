package com.clean.files

import org.junit.Assert.assertEquals
import org.junit.Test

class FilenameConflictTest {

    private fun resolveDuplicateName(existingNames: Set<String>, originalName: String, isDirectory: Boolean): String {
        var destName = originalName
        if (existingNames.contains(destName)) {
            val baseName = if (isDirectory) originalName else originalName.substringBeforeLast('.', originalName)
            val ext = if (isDirectory) "" else originalName.substringAfterLast('.', "")
            var counter = 1
            while (existingNames.contains(destName)) {
                destName = if (isDirectory || ext.isEmpty() || ext == originalName) {
                    "${baseName}_copy$counter"
                } else {
                    "${baseName}_copy$counter.$ext"
                }
                counter++
            }
        }
        return destName
    }

    @Test
    fun testFileDuplicateResolutionSingleConflict() {
        val existing = setOf("document.pdf")
        val resolved = resolveDuplicateName(existing, "document.pdf", isDirectory = false)
        assertEquals("document_copy1.pdf", resolved)
    }

    @Test
    fun testFileDuplicateResolutionMultipleConflicts() {
        val existing = setOf("document.pdf", "document_copy1.pdf", "document_copy2.pdf")
        val resolved = resolveDuplicateName(existing, "document.pdf", isDirectory = false)
        assertEquals("document_copy3.pdf", resolved)
    }

    @Test
    fun testFolderDuplicateResolution() {
        val existing = setOf("Music", "Music_copy1")
        val resolved = resolveDuplicateName(existing, "Music", isDirectory = true)
        assertEquals("Music_copy2", resolved)
    }

    @Test
    fun testNonConflictingFilename() {
        val existing = setOf("other.txt")
        val resolved = resolveDuplicateName(existing, "unique.txt", isDirectory = false)
        assertEquals("unique.txt", resolved)
    }
}
