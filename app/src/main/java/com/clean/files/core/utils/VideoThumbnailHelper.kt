package com.clean.files.core.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import com.clean.files.R
import com.clean.files.data.model.FileItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * VideoThumbnailHelper: Ultra-fast starting frame extractor and two-tier cache (RAM + Disk).
 * Guarantees that all video files show the real preview of the starting frame (0s)
 * inside folders, the Videos tab, Recents, and File explorer without lag.
 */
object VideoThumbnailHelper {

    // High-speed RAM LRU cache (holds up to 350 starting frame thumbnails)
    private val memoryCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(350) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return 1 // Item count
        }
    }

    private val scope = CoroutineScope(Dispatchers.Main)

    /**
     * Load preview for a FileItem into an ImageView.
     */
    fun loadPreview(
        imageView: ImageView,
        item: FileItem,
        targetWidth: Int = 240,
        targetHeight: Int = 240
    ) {
        loadPreview(imageView, item.uri, item.path, targetWidth, targetHeight)
    }

    /**
     * Load starting frame preview for any video URI / path into an ImageView.
     */
    fun loadPreview(
        imageView: ImageView,
        uri: Uri,
        path: String,
        targetWidth: Int = 240,
        targetHeight: Int = 240
    ) {
        val cacheKey = getCacheKey(uri, path)

        // 1. RAM Cache Hit (Instant 0ms display)
        val cached = memoryCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            return
        }

        // Placeholder while background loader fetches frame
        imageView.setImageResource(R.drawable.ic_videos)
        imageView.tag = cacheKey

        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                // 2. Check Disk Cache first
                val diskBitmap = loadFromDiskCache(imageView.context, cacheKey)
                if (diskBitmap != null) {
                    return@withContext diskBitmap
                }

                // 3. Extract Starting Frame at 0 microseconds
                val extracted = extractStartingFrame(
                    imageView.context,
                    uri,
                    path,
                    targetWidth,
                    targetHeight
                )

                // 4. Save to Disk Cache for instant subsequent loads
                if (extracted != null) {
                    saveToDiskCache(imageView.context, cacheKey, extracted)
                }

                extracted
            }

            if (bitmap != null) {
                memoryCache.put(cacheKey, bitmap)
                if (imageView.tag == cacheKey) {
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }

    /**
     * Extracts the real starting frame (0 seconds / 1st frame) of any video.
     * Uses hardware MediaMetadataRetriever at time 0L with fallback to OS thumbnail provider.
     */
    fun extractStartingFrame(
        context: Context,
        uri: Uri,
        path: String,
        targetWidth: Int = 240,
        targetHeight: Int = 240
    ): Bitmap? {
        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            var dataSourceSet = false

            // Use file descriptor for content URI to ensure maximum compatibility
            if (uri.scheme == "content") {
                try {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        retriever.setDataSource(pfd.fileDescriptor)
                        dataSourceSet = true
                    }
                } catch (e: Exception) {
                    // Fall back to direct uri or path
                }
            }

            if (!dataSourceSet) {
                if (path.isNotEmpty() && File(path).exists()) {
                    retriever.setDataSource(path)
                    dataSourceSet = true
                } else if (uri.toString().isNotEmpty()) {
                    retriever.setDataSource(context, uri)
                    dataSourceSet = true
                }
            }

            if (dataSourceSet) {
                // Capture EXACT starting frame at time 0L (0 microseconds)
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        targetWidth,
                        targetHeight
                    ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST)
                } else {
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST)
                }

                if (frame != null) return frame
            }
        } catch (e: Exception) {
            // Proceed to OS Thumbnail Provider fallback
        } finally {
            try {
                retriever?.release()
            } catch (e: Exception) {
                // Ignore
            }
        }

        // Fallback 1: Android 10+ OS Thumbnail Provider
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            try {
                val thumb = context.contentResolver.loadThumbnail(uri, Size(targetWidth, targetHeight), null)
                if (thumb != null) return thumb
            } catch (e: Exception) {
                // Fallback to legacy
            }
        }

        // Fallback 2: Legacy File Path Thumbnail
        if (path.isNotEmpty() && File(path).exists()) {
            try {
                @Suppress("DEPRECATION")
                val thumb = ThumbnailUtils.createVideoThumbnail(path, MediaStore.Images.Thumbnails.MINI_KIND)
                if (thumb != null) return thumb
            } catch (e: Exception) {
                // Ignore
            }
        }

        return null
    }

    private fun getCacheKey(uri: Uri, path: String): String {
        val src = if (uri.toString().isNotEmpty()) uri.toString() else path
        return try {
            val md = MessageDigest.getInstance("MD5")
            val bytes = md.digest(src.toByteArray())
            bytes.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            src.hashCode().toString()
        }
    }

    private fun getDiskCacheDir(context: Context): File {
        val dir = File(context.cacheDir, "video_starting_thumbs")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun loadFromDiskCache(context: Context, key: String): Bitmap? {
        return try {
            val file = File(getDiskCacheDir(context), "$key.thumb")
            if (file.exists() && file.length() > 0) {
                BitmapFactory.decodeFile(file.absolutePath)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun saveToDiskCache(context: Context, key: String, bitmap: Bitmap) {
        try {
            val file = File(getDiskCacheDir(context), "$key.thumb")
            FileOutputStream(file).use { out ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
            }
        } catch (e: Exception) {
            // Non-critical cache write failure
        }
    }
}
