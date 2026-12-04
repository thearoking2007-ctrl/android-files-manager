package com.clean.files.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.model.StorageDrive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class FileRepository(private val context: Context) {

    /**
     * Get storage drives: Internal Storage and Removable SD Card / USB OTG.
     */
    suspend fun getStorageDrives(): List<StorageDrive> = withContext(Dispatchers.IO) {
        val drives = mutableListOf<StorageDrive>()

        // 1. Internal Storage
        try {
            val internalPath = Environment.getExternalStorageDirectory().absolutePath
            val statFs = StatFs(internalPath)
            val blockSize = statFs.blockSizeLong
            val totalBlocks = statFs.blockCountLong
            val availableBlocks = statFs.availableBlocksLong

            val totalBytes = totalBlocks * blockSize
            val freeBytes = availableBlocks * blockSize

            drives.add(
                StorageDrive(
                    id = "internal",
                    name = "Internal Storage",
                    path = internalPath,
                    totalBytes = totalBytes,
                    freeBytes = freeBytes,
                    isRemovable = false,
                    isAvailable = true
                )
            )
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 2. Removable Storage (SD Card / OTG)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                for (volume in storageManager.storageVolumes) {
                    if (volume.isRemovable) {
                        val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            volume.directory?.absolutePath
                        } else {
                            try {
                                val getPathMethod = volume.javaClass.getMethod("getPath")
                                getPathMethod.invoke(volume) as? String
                            } catch (e: Exception) {
                                null
                            }
                        }

                        if (path != null && File(path).exists()) {
                            val statFs = StatFs(path)
                            val totalBytes = statFs.blockCountLong * statFs.blockSizeLong
                            val freeBytes = statFs.availableBlocksLong * statFs.blockSizeLong

                            drives.add(
                                StorageDrive(
                                    id = "sd_card",
                                    name = volume.getDescription(context) ?: "SD Card",
                                    path = path,
                                    totalBytes = totalBytes,
                                    freeBytes = freeBytes,
                                    isRemovable = true,
                                    isAvailable = true
                                )
                            )
                        }
                    }
                }
            } else {
                // Pre-Nougat fallback using externalFilesDirs
                val externalDirs = context.getExternalFilesDirs(null)
                if (externalDirs.size > 1 && externalDirs[1] != null) {
                    val sdPath = externalDirs[1].absolutePath.substringBefore("/Android")
                    val sdFile = File(sdPath)
                    if (sdFile.exists()) {
                        val statFs = StatFs(sdPath)
                        val totalBytes = statFs.blockCountLong * statFs.blockSizeLong
                        val freeBytes = statFs.availableBlocksLong * statFs.blockSizeLong

                        drives.add(
                            StorageDrive(
                                id = "sd_card",
                                name = "SD Card",
                                path = sdPath,
                                totalBytes = totalBytes,
                                freeBytes = freeBytes,
                                isRemovable = true,
                                isAvailable = true
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        drives
    }

    /**
     * Get folder contents for "This PC" / File Explorer browsing.
     */
    suspend fun getFolderContents(folderPath: String): List<FileItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<FileItem>()
        val directory = File(folderPath)

        if (directory.exists() && directory.isDirectory) {
            val fileList = directory.listFiles() ?: emptyArray()

            for (file in fileList) {
                // Ignore hidden files starting with '.'
                if (file.name.startsWith(".")) continue

                val isDir = file.isDirectory
                val mimeType = if (isDir) "resource/folder" else ""
                val category = if (isDir) FileCategory.OTHER else FileUtils.getCategoryForFile(file.name, null)

                items.add(
                    FileItem(
                        id = file.hashCode().toLong(),
                        uri = Uri.fromFile(file),
                        name = file.name,
                        path = file.absolutePath,
                        size = if (isDir) 0L else file.length(),
                        dateModified = file.lastModified() / 1000,
                        mimeType = mimeType,
                        isDirectory = isDir,
                        category = category
                    )
                )
            }
        }

        // Directories first, then alphabetically
        items.sortWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        items
    }

    /**
     * Create new folder in specified directory.
     */
    suspend fun createFolder(parentPath: String, folderName: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val newDir = File(parentPath, folderName)
            if (!newDir.exists()) {
                newDir.mkdirs()
            } else false
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Query Recent Files across all formats.
     * Robust implementation that will NEVER throw syntax errors with LIMIT.
     * Includes filesystem scan fallback.
     */
    suspend fun getRecentFiles(limit: Int = 150): List<FileItem> = withContext(Dispatchers.IO) {
        val files = mutableListOf<FileItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )

        val selection = "${MediaStore.Files.FileColumns.SIZE} > 0"

        try {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val queryArgs = Bundle().apply {
                    putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    )
                    putInt(
                        ContentResolver.QUERY_ARG_SORT_DIRECTION,
                        ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                    )
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                }
                context.contentResolver.query(collection, projection, queryArgs, null)
            } else {
                context.contentResolver.query(
                    collection,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                )
            }

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val pathCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

                var count = 0
                while (it.moveToNext() && count < limit) {
                    val id = it.getLong(idCol)
                    val name = it.getString(nameCol) ?: "File"
                    val path = it.getString(pathCol) ?: ""
                    val size = it.getLong(sizeCol)
                    val dateModified = it.getLong(dateCol)
                    val mimeType = it.getString(mimeCol) ?: ""

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val category = FileUtils.getCategoryForFile(name, mimeType)

                    files.add(
                        FileItem(
                            id = id,
                            uri = contentUri,
                            name = name,
                            path = path,
                            size = size,
                            dateModified = dateModified,
                            mimeType = mimeType,
                            category = category
                        )
                    )
                    count++
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Direct File System Fallback if MediaStore returned empty
        if (files.isEmpty()) {
            val fallbackDirs = listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            )

            for (dir in fallbackDirs) {
                if (dir != null && dir.exists()) {
                    dir.listFiles()?.filter { it.isFile && it.length() > 0 }?.forEach { file ->
                        files.add(
                            FileItem(
                                id = file.hashCode().toLong(),
                                uri = Uri.fromFile(file),
                                name = file.name,
                                path = file.absolutePath,
                                size = file.length(),
                                dateModified = file.lastModified() / 1000,
                                mimeType = "",
                                category = FileUtils.getCategoryForFile(file.name, null)
                            )
                        )
                    }
                }
            }
            files.sortByDescending { it.dateModified }
        }

        files
    }

    /**
     * Query all Photos/Images sorted by date taken.
     */
    suspend fun getPhotos(): List<FileItem> = withContext(Dispatchers.IO) {
        val photos = mutableListOf<FileItem>()
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATA,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.MIME_TYPE
        )

        try {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val queryArgs = Bundle().apply {
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.Images.Media.DATE_MODIFIED)
                    )
                    putInt(
                        ContentResolver.QUERY_ARG_SORT_DIRECTION,
                        ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                    )
                }
                context.contentResolver.query(collection, projection, queryArgs, null)
            } else {
                context.contentResolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
                )
            }

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val pathCol = it.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val mimeCol = it.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)

                while (it.moveToNext()) {
                    val id = it.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    photos.add(
                        FileItem(
                            id = id,
                            uri = contentUri,
                            name = it.getString(nameCol) ?: "Image",
                            path = it.getString(pathCol) ?: "",
                            size = it.getLong(sizeCol),
                            dateModified = it.getLong(dateCol),
                            mimeType = it.getString(mimeCol) ?: "image/jpeg",
                            category = FileCategory.IMAGE
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        photos
    }

    /**
     * Query all Video files with duration metadata.
     */
    suspend fun getVideos(): List<FileItem> = withContext(Dispatchers.IO) {
        val videos = mutableListOf<FileItem>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DURATION
        )

        try {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val queryArgs = Bundle().apply {
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.Video.Media.DATE_MODIFIED)
                    )
                    putInt(
                        ContentResolver.QUERY_ARG_SORT_DIRECTION,
                        ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                    )
                }
                context.contentResolver.query(collection, projection, queryArgs, null)
            } else {
                context.contentResolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
                )
            }

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val pathCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val mimeCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val durationCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

                while (it.moveToNext()) {
                    val id = it.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    videos.add(
                        FileItem(
                            id = id,
                            uri = contentUri,
                            name = it.getString(nameCol) ?: "Video",
                            path = it.getString(pathCol) ?: "",
                            size = it.getLong(sizeCol),
                            dateModified = it.getLong(dateCol),
                            mimeType = it.getString(mimeCol) ?: "video/mp4",
                            durationMs = it.getLong(durationCol),
                            category = FileCategory.VIDEO
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        videos
    }

    /**
     * Query all Music / Audio tracks with artist & duration metadata.
     */
    suspend fun getMusic(): List<FileItem> = withContext(Dispatchers.IO) {
        val musicList = mutableListOf<FileItem>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID
        )

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"

        try {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val queryArgs = Bundle().apply {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.Audio.Media.TITLE)
                    )
                    putInt(
                        ContentResolver.QUERY_ARG_SORT_DIRECTION,
                        ContentResolver.QUERY_SORT_DIRECTION_ASCENDING
                    )
                }
                context.contentResolver.query(collection, projection, queryArgs, null)
            } else {
                context.contentResolver.query(
                    collection,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Audio.Media.TITLE} ASC"
                )
            }

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val pathCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val mimeCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val durationCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val artistCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = it.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)

                while (it.moveToNext()) {
                    val id = it.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val albumId = if (albumIdCol >= 0) it.getLong(albumIdCol) else -1L
                    val albumArtUri = if (albumId > 0) {
                        ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString()
                    } else null

                    musicList.add(
                        FileItem(
                            id = id,
                            uri = contentUri,
                            name = it.getString(nameCol) ?: "Audio",
                            path = it.getString(pathCol) ?: "",
                            size = it.getLong(sizeCol),
                            dateModified = it.getLong(dateCol),
                            mimeType = it.getString(mimeCol) ?: "audio/mpeg",
                            durationMs = it.getLong(durationCol),
                            artist = it.getString(artistCol),
                            album = it.getString(albumCol),
                            category = FileCategory.AUDIO,
                            albumArtUrl = albumArtUri
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        musicList
    }

    /**
     * Query files filtered by category (APKs, Documents, Downloads, Archives).
     * NEVER shows the category boxes — purely queries the matching files.
     */
    suspend fun getCategoryFiles(category: FileCategory): List<FileItem> = withContext(Dispatchers.IO) {
        val allFiles = mutableListOf<FileItem>()

        if (category == FileCategory.DOWNLOAD) {
            val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (downloadDir != null && downloadDir.exists()) {
                downloadDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                    allFiles.add(
                        FileItem(
                            id = file.hashCode().toLong(),
                            uri = Uri.fromFile(file),
                            name = file.name,
                            path = file.absolutePath,
                            size = file.length(),
                            dateModified = file.lastModified() / 1000,
                            mimeType = "",
                            category = FileUtils.getCategoryForFile(file.name, null)
                        )
                    )
                }
            }
            return@withContext allFiles.sortedByDescending { it.dateModified }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )

        try {
            val cursor = context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val pathCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

                while (it.moveToNext()) {
                    val name = it.getString(nameCol) ?: continue
                    val mime = it.getString(mimeCol)
                    val cat = FileUtils.getCategoryForFile(name, mime)

                    if (cat == category) {
                        val id = it.getLong(idCol)
                        allFiles.add(
                            FileItem(
                                id = id,
                                uri = ContentUris.withAppendedId(collection, id),
                                name = name,
                                path = it.getString(pathCol) ?: "",
                                size = it.getLong(sizeCol),
                                dateModified = it.getLong(dateCol),
                                mimeType = mime ?: "",
                                category = cat
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Direct search fallback for APKs or Documents if MediaStore query was empty
        if (allFiles.isEmpty()) {
            val root = Environment.getExternalStorageDirectory()
            scanFilesRecursively(root, category, allFiles, maxDepth = 4)
            allFiles.sortByDescending { it.dateModified }
        }

        allFiles
    }

    private fun scanFilesRecursively(dir: File, targetCat: FileCategory, results: MutableList<FileItem>, maxDepth: Int) {
        if (maxDepth <= 0 || !dir.exists() || !dir.isDirectory || dir.name.startsWith(".")) return
        try {
            dir.listFiles()?.forEach { file ->
                if (file.isDirectory && !file.name.startsWith(".")) {
                    scanFilesRecursively(file, targetCat, results, maxDepth - 1)
                } else if (file.isFile && file.length() > 0) {
                    val cat = FileUtils.getCategoryForFile(file.name, null)
                    if (cat == targetCat) {
                        results.add(
                            FileItem(
                                id = file.hashCode().toLong(),
                                uri = Uri.fromFile(file),
                                name = file.name,
                                path = file.absolutePath,
                                size = file.length(),
                                dateModified = file.lastModified() / 1000,
                                mimeType = "",
                                category = cat
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            // Ignore permission restricted folders like Android/data
        }
    }

    /**
     * Delete a single file or folder safely.
     *
     * Root cause of previous silent failures:
     * - Filesystem-scanned items have file:// URIs; contentResolver.delete(file://) always returns 0.
     * - Directories need deleteRecursively(), not File.delete() (which only removes empty dirs).
     * - content:// MediaStore URIs need contentResolver.delete(); File.delete() may silently fail
     *   on Android 10+ even with MANAGE_EXTERNAL_STORAGE if the path is incorrect.
     *
     * This implementation handles all cases in the correct priority order.
     */
    suspend fun deleteFile(item: FileItem): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = File(item.path)

            // Case 1: Directory — use recursive file deletion, then notify MediaStore
            if (item.isDirectory || file.isDirectory) {
                return@withContext deleteFolder(file)
            }

            // Case 2: content:// MediaStore URI — try MediaStore delete first
            val uriScheme = item.uri.scheme
            if (uriScheme == "content") {
                try {
                    val deletedRows = context.contentResolver.delete(item.uri, null, null)
                    if (deletedRows > 0) {
                        try { context.contentResolver.notifyChange(item.uri, null) } catch (_: Exception) {}
                        return@withContext true
                    }
                } catch (e: SecurityException) {
                    // On API 29+ without MANAGE_EXTERNAL_STORAGE, this may fail
                    e.printStackTrace()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // Case 3: Fallback — direct File deletion for file:// URIs or if MediaStore failed
            if (file.exists()) {
                val deleted = file.delete()
                if (deleted) {
                    // Rescan so MediaStore removes stale entry
                    MediaScannerConnection.scanFile(context, arrayOf(item.path), null, null)
                }
                return@withContext deleted
            }

            // File doesn't exist — treat as already deleted (success)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Delete a folder and all its contents recursively.
     * Notifies MediaStore after so stale entries disappear from listings.
     */
    private fun deleteFolder(dir: File): Boolean {
        return try {
            val success = dir.deleteRecursively()
            if (success) {
                // Rescan parent so MediaStore removes stale entries for all deleted files
                val parentPath = dir.parent ?: dir.absolutePath
                MediaScannerConnection.scanFile(context, arrayOf(parentPath), null, null)
            }
            success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Bulk-delete a list of files/folders.
     * Returns Pair(successCount, failCount).
     */
    suspend fun deleteFiles(items: List<FileItem>): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var successCount = 0
        var failCount = 0
        for (item in items) {
            if (deleteFile(item)) successCount++ else failCount++
        }
        Pair(successCount, failCount)
    }

    /**
     * Request a system-level delete dialog for files that require it (Android R+).
     * Returns an IntentSender the caller should launch with startIntentSenderForResult.
     * Only works for content:// MediaStore URIs, not file:// URIs.
     */
    fun createDeleteRequest(items: List<FileItem>): android.content.IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val contentUris = items.filter { it.uri.scheme == "content" }.map { it.uri }
            if (contentUris.isEmpty()) return null
            MediaStore.createDeleteRequest(context.contentResolver, contentUris).intentSender
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Rename file safely.
     */
    suspend fun renameFile(item: FileItem, newName: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = File(item.path)
            if (file.exists()) {
                val dest = File(file.parentFile, newName)
                return@withContext file.renameTo(dest)
            }
            false
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Copy files/folders to destination directory.
     * Notifies MediaStore after each successful copy so destination lists update.
     */
    suspend fun copyFiles(items: List<FileItem>, targetDir: File): Int = withContext(Dispatchers.IO) {
        var copiedCount = 0
        val copiedPaths = mutableListOf<String>()
        try {
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }
            for (item in items) {
                val src = File(item.path)
                if (src.exists()) {
                    var dest = File(targetDir, src.name)
                    if (dest.exists()) {
                        val baseName = src.name.substringBeforeLast('.')
                        val ext = src.extension
                        var counter = 1
                        while (dest.exists()) {
                            val newName = if (src.isDirectory || ext.isEmpty()) {
                                "${baseName}_copy$counter"
                            } else {
                                "${baseName}_copy$counter.$ext"
                            }
                            dest = File(targetDir, newName)
                            counter++
                        }
                    }
                    if (src.isDirectory) {
                        src.copyRecursively(dest, overwrite = true)
                    } else {
                        src.copyTo(dest, overwrite = true)
                    }
                    copiedCount++
                    copiedPaths.add(dest.absolutePath)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // Notify MediaStore so destination appears in listings immediately
        if (copiedPaths.isNotEmpty()) {
            MediaScannerConnection.scanFile(context, copiedPaths.toTypedArray(), null, null)
        }
        copiedCount
    }

    /**
     * Move files/folders to destination directory (Cut & Paste).
     * Tries fast renameTo first; falls back to copy+delete for cross-volume moves.
     * Notifies MediaStore for both source removal and destination addition.
     */
    suspend fun moveFiles(items: List<FileItem>, targetDir: File): Int = withContext(Dispatchers.IO) {
        var movedCount = 0
        val removedPaths = mutableListOf<String>()
        val addedPaths = mutableListOf<String>()
        try {
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }
            for (item in items) {
                val src = File(item.path)
                if (src.exists()) {
                    val dest = File(targetDir, src.name)
                    val renamed = src.renameTo(dest)
                    if (renamed) {
                        movedCount++
                        removedPaths.add(item.path)
                        addedPaths.add(dest.absolutePath)
                    } else {
                        // Fallback: copy then delete (handles cross-volume)
                        try {
                            val copied = if (src.isDirectory) {
                                src.copyRecursively(dest, overwrite = true)
                                true
                            } else {
                                src.copyTo(dest, overwrite = true)
                                true
                            }
                            if (copied) {
                                if (src.isDirectory) src.deleteRecursively() else src.delete()
                                // Also attempt MediaStore delete for source
                                try {
                                    context.contentResolver.delete(item.uri, null, null)
                                } catch (_: Exception) {}
                                movedCount++
                                removedPaths.add(item.path)
                                addedPaths.add(dest.absolutePath)
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // Rescan both source paths (to remove stale entries) and destination paths (to add new entries)
        val allPaths = (removedPaths + addedPaths).toTypedArray()
        if (allPaths.isNotEmpty()) {
            MediaScannerConnection.scanFile(context, allPaths, null, null)
        }
        movedCount
    }

    /**
     * Compress items to a target ZIP file.
     */
    suspend fun compressFiles(items: List<FileItem>, targetZip: File): Boolean = withContext(Dispatchers.IO) {
        val files = items.map { File(it.path) }.filter { it.exists() }
        com.clean.files.core.utils.ArchiveUtils.compressFiles(files, targetZip)
    }

    /**
     * Extract archive to destination directory.
     */
    suspend fun extractArchive(archiveItem: FileItem, targetDir: File): Boolean = withContext(Dispatchers.IO) {
        val file = File(archiveItem.path)
        com.clean.files.core.utils.ArchiveUtils.extractZip(file, targetDir)
    }


    /**
     * Group Music into folders (e.g. Recorder, Music, Vibe, Download).
     */
    suspend fun getMusicFolders(): List<com.clean.files.data.model.MediaFolder> = withContext(Dispatchers.IO) {
        val allMusic = getMusic()
        val folderMap = mutableMapOf<String, MutableList<FileItem>>()

        for (item in allMusic) {
            val parentPath = if (item.path.isNotEmpty()) {
                File(item.path).parent ?: "Music"
            } else "Music"
            val list = folderMap.getOrPut(parentPath) { mutableListOf() }
            list.add(item)
        }

        folderMap.map { (path, items) ->
            val folderName = File(path).name.ifEmpty { "Music" }
            val totalBytes = items.sumOf { it.size }
            com.clean.files.data.model.MediaFolder(
                id = path.hashCode().toString(),
                name = folderName,
                path = path,
                itemCount = items.size,
                totalSizeBytes = totalBytes,
                coverUri = items.firstOrNull()?.uri,
                isVideo = false
            )
        }.sortedByDescending { it.itemCount }
    }

    suspend fun getMusicInFolder(folderPath: String): List<FileItem> = withContext(Dispatchers.IO) {
        val allMusic = getMusic()
        allMusic.filter {
            val parent = File(it.path).parent
            parent == folderPath
        }
    }

    /**
     * Group Videos into folders (e.g. Camera, WhatsApp Video, Download, Movies).
     */
    suspend fun getVideoFolders(): List<com.clean.files.data.model.MediaFolder> = withContext(Dispatchers.IO) {
        val allVideos = getVideos()
        val folderMap = mutableMapOf<String, MutableList<FileItem>>()

        for (item in allVideos) {
            val parentPath = if (item.path.isNotEmpty()) {
                File(item.path).parent ?: "Videos"
            } else "Videos"
            val list = folderMap.getOrPut(parentPath) { mutableListOf() }
            list.add(item)
        }

        folderMap.map { (path, items) ->
            val folderName = File(path).name.ifEmpty { "Videos" }
            val totalBytes = items.sumOf { it.size }
            com.clean.files.data.model.MediaFolder(
                id = path.hashCode().toString(),
                name = folderName,
                path = path,
                itemCount = items.size,
                totalSizeBytes = totalBytes,
                coverUri = items.firstOrNull()?.uri,
                isVideo = true
            )
        }.sortedByDescending { it.itemCount }
    }

    suspend fun getVideosInFolder(folderPath: String): List<FileItem> = withContext(Dispatchers.IO) {
        val allVideos = getVideos()
        allVideos.filter {
            val parent = File(it.path).parent
            parent == folderPath
        }
    }

    /**
     * Utility sorting function for lists of FileItems.
     */
    fun sortFiles(files: List<FileItem>, sortOption: SortOption): List<FileItem> {
        return when (sortOption) {
            SortOption.DATE_DESC -> files.sortedByDescending { it.dateModified }
            SortOption.DATE_ASC -> files.sortedBy { it.dateModified }
            SortOption.NAME_ASC -> files.sortedBy { it.name.lowercase() }
            SortOption.NAME_DESC -> files.sortedByDescending { it.name.lowercase() }
            SortOption.SIZE_DESC -> files.sortedByDescending { it.size }
            SortOption.SIZE_ASC -> files.sortedBy { it.size }
            SortOption.TYPE_ASC -> files.sortedBy { if (it.isDirectory) "0" else (it.mimeType.ifEmpty { it.name.substringAfterLast('.', "") }).lowercase() }
            SortOption.TYPE_DESC -> files.sortedByDescending { if (it.isDirectory) "0" else (it.mimeType.ifEmpty { it.name.substringAfterLast('.', "") }).lowercase() }
        }
    }
}
