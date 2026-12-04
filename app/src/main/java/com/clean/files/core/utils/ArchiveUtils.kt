package com.clean.files.core.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ArchiveUtils {

    fun isArchiveFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in listOf("zip", "jar", "apk", "tar", "gz")
    }

    fun isArchiveName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in listOf("zip", "jar", "apk", "tar", "gz")
    }

    suspend fun compressFiles(sourceFiles: List<File>, targetZip: File): Boolean = withContext(Dispatchers.IO) {
        try {
            if (targetZip.exists()) {
                targetZip.delete()
            }
            targetZip.parentFile?.mkdirs()

            ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZip))).use { zos ->
                val buffer = ByteArray(32 * 1024)
                for (src in sourceFiles) {
                    if (src.exists()) {
                        addFileToZip(src, "", zos, buffer)
                    }
                }
            }
            targetZip.exists() && targetZip.length() > 0
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun addFileToZip(file: File, parentPath: String, zos: ZipOutputStream, buffer: ByteArray) {
        val entryName = if (parentPath.isEmpty()) file.name else "$parentPath/${file.name}"
        if (file.isDirectory) {
            val dirEntryName = if (entryName.endsWith("/")) entryName else "$entryName/"
            zos.putNextEntry(ZipEntry(dirEntryName))
            zos.closeEntry()
            val children = file.listFiles() ?: emptyArray()
            for (child in children) {
                addFileToZip(child, entryName, zos, buffer)
            }
        } else {
            zos.putNextEntry(ZipEntry(entryName))
            BufferedInputStream(FileInputStream(file)).use { bis ->
                var bytesRead: Int
                while (bis.read(buffer).also { bytesRead = it } != -1) {
                    zos.write(buffer, 0, bytesRead)
                }
            }
            zos.closeEntry()
        }
    }

    suspend fun extractZip(zipFile: File, destDir: File): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!zipFile.exists()) return@withContext false
            destDir.mkdirs()
            val canonicalDestDirPath = destDir.canonicalPath

            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buffer = ByteArray(32 * 1024)
                var entry: ZipEntry? = zis.nextEntry

                while (entry != null) {
                    val newFile = File(destDir, entry.name)
                    val canonicalNewFilePath = newFile.canonicalPath

                    // ZipSlip security vulnerability check
                    if (!canonicalNewFilePath.startsWith(canonicalDestDirPath + File.separator) &&
                        canonicalNewFilePath != canonicalDestDirPath
                    ) {
                        throw SecurityException("Zip entry is outside the target dir: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        newFile.mkdirs()
                    } else {
                        newFile.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(newFile)).use { bos ->
                            var len: Int
                            while (zis.read(buffer).also { len = it } != -1) {
                                bos.write(buffer, 0, len)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
