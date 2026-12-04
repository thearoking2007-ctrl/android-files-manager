package com.clean.files.core.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.ui.player.VideoPlayerActivity
import com.clean.files.ui.viewers.ImageViewerActivity
import com.clean.files.ui.viewers.PdfViewerActivity
import com.clean.files.ui.viewers.TextEditorActivity
import com.clean.files.ui.viewers.TextViewerActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileUtils {

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        val index = digitGroups.coerceIn(0, units.size - 1)
        val value = bytes / Math.pow(1024.0, index.toDouble())
        return String.format(Locale.getDefault(), "%.1f %s", value, units[index])
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0) return "00:00"
        val totalSeconds = durationMs / 1000
        val seconds = totalSeconds % 60
        val minutes = (totalSeconds / 60) % 60
        val hours = totalSeconds / 3600
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDate(timestampSec: Long): String {
        val date = Date(timestampSec * 1000)
        val sdf = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
        return sdf.format(date)
    }

    fun getCategoryForFile(name: String, mimeType: String?): FileCategory {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext == "apk" -> FileCategory.APK
            ext in listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub") -> FileCategory.DOCUMENT
            ext in listOf("zip", "rar", "7z", "tar", "gz") -> FileCategory.ARCHIVE
            mimeType?.startsWith("image/") == true || ext in listOf("jpg", "jpeg", "png", "webp", "gif", "heic", "svg", "bmp") -> FileCategory.IMAGE
            mimeType?.startsWith("video/") == true || ext in listOf("mp4", "mkv", "webm", "avi", "mov", "flv", "3gp", "ts") -> FileCategory.VIDEO
            mimeType?.startsWith("audio/") == true || ext in listOf("mp3", "aac", "wav", "flac", "ogg", "m4a", "opus") -> FileCategory.AUDIO
            else -> FileCategory.OTHER
        }
    }

    /**
     * Universal File Opener: Routes files directly to specialized internal viewers
     * or standard Android system intents.
     */
    fun openFile(context: Context, item: FileItem) {
        val ext = item.name.substringAfterLast('.', "").lowercase(Locale.ROOT)

        when {
            // Video -> VLC-Grade Video Player Activity
            item.category == FileCategory.VIDEO || ext in listOf("mp4", "mkv", "webm", "avi", "mov", "flv", "3gp", "ts") -> {
                val intent = Intent(context, VideoPlayerActivity::class.java).apply {
                    putExtra("EXTRA_VIDEO_URI", item.uri.toString())
                    putExtra("EXTRA_VIDEO_TITLE", item.name)
                }
                context.startActivity(intent)
            }

            // Image -> Fullscreen Photo Viewer
            item.category == FileCategory.IMAGE || ext in listOf("jpg", "jpeg", "png", "webp", "gif", "heic", "svg", "bmp") -> {
                val intent = Intent(context, ImageViewerActivity::class.java).apply {
                    putExtra("EXTRA_IMAGE_URI", item.uri.toString())
                    putExtra("EXTRA_IMAGE_NAME", item.name)
                    putExtra("EXTRA_IMAGE_PATH", item.path)
                    putExtra("EXTRA_IMAGE_SIZE", item.size)
                    putExtra("EXTRA_IMAGE_DATE", item.dateModified)
                    putExtra("EXTRA_IMAGE_MIME", item.mimeType)
                }
                context.startActivity(intent)
            }

            // PDF Document -> Native Zero-Dependency PDF Viewer
            ext == "pdf" -> {
                val intent = Intent(context, PdfViewerActivity::class.java).apply {
                    putExtra("EXTRA_FILE_URI", item.uri.toString())
                    putExtra("EXTRA_FILE_PATH", item.path)
                    putExtra("EXTRA_FILE_NAME", item.name)
                }
                context.startActivity(intent)
            }

            // Text / Code Documents -> Universal Text & Code Editor
            ext in listOf(
                "txt", "log", "json", "xml", "md", "java", "kt", "py", "html", "css", "c", "cpp",
                "js", "ts", "sql", "sh", "ini", "conf", "yml", "yaml", "csv", "properties", "gradle",
                "bat", "tsv", "json5", "toml", "env", "mdx", "dart", "rs", "go", "php", "rb", "swift"
            ) -> {
                val intent = Intent(context, TextEditorActivity::class.java).apply {
                    putExtra("EXTRA_FILE_URI", item.uri.toString())
                    putExtra("EXTRA_FILE_PATH", item.path)
                    putExtra("EXTRA_FILE_NAME", item.name)
                }
                context.startActivity(intent)
            }

            // Audio -> Play in Main Music Player with 300% Boost & Audio Effects
            item.category == FileCategory.AUDIO || ext in listOf("mp3", "aac", "wav", "flac", "ogg", "m4a", "opus") -> {
                if (context is com.clean.files.ui.MainActivity) {
                    context.playTrack(item)
                } else {
                    val intent = Intent(context, com.clean.files.ui.MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("EXTRA_PLAY_TRACK_URI", item.uri.toString())
                        putExtra("EXTRA_PLAY_TRACK_NAME", item.name)
                        putExtra("EXTRA_PLAY_TRACK_ARTIST", item.artist)
                        putExtra("EXTRA_PLAY_TRACK_PATH", item.path)
                    }
                    context.startActivity(intent)
                }
            }

            // APK -> Install Package Intent
            ext == "apk" -> {
                installApk(context, item)
            }

            // Fallback -> Open with System Intent
            else -> {
                openWithSystem(context, item)
            }
        }
    }

    fun installApk(context: Context, item: FileItem) {
        try {
            val contentUri = if (item.uri.scheme == "content") {
                item.uri
            } else {
                val file = File(item.path)
                FileProvider.getUriForFile(context, "com.clean.files.fileprovider", file)
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
            openWithSystem(context, item)
        }
    }

    fun shareFile(context: Context, item: FileItem) {
        try {
            val shareUri = if (item.uri.scheme == "content") {
                item.uri
            } else {
                FileProvider.getUriForFile(context, "com.clean.files.fileprovider", File(item.path))
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType.ifEmpty { "*/*" }
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${item.name}"))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun openWith(context: Context, item: FileItem) {
        try {
            val contentUri = if (item.uri.scheme == "content") {
                item.uri
            } else {
                FileProvider.getUriForFile(context, "com.clean.files.fileprovider", File(item.path))
            }
            val ext = item.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val mimeType = item.mimeType.ifEmpty {
                when (ext) {
                    "doc" -> "application/msword"
                    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    "xls" -> "application/vnd.ms-excel"
                    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    "ppt" -> "application/vnd.ms-powerpoint"
                    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                    "pdf" -> "application/pdf"
                    "epub" -> "application/epub+zip"
                    "zip" -> "application/zip"
                    "rar" -> "application/x-rar-compressed"
                    "7z" -> "application/x-7z-compressed"
                    else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                }
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open with"))
        } catch (e: Exception) {
            e.printStackTrace()
            android.widget.Toast.makeText(context, "No app found to open this file", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun openWithSystem(context: Context, item: FileItem) {
        openWith(context, item)
    }
}
