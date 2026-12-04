package com.clean.files.core.utils

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options

/**
 * VideoThumbnailFetcher: Integrates seamlessly with Coil to decode starting frames for video files.
 */
class VideoThumbnailFetcher(
    private val data: Uri,
    private val options: Options,
    private val context: Context
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val bitmap = VideoThumbnailHelper.extractStartingFrame(context, data, data.path ?: "", 240, 240)
            ?: return null

        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = true,
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val scheme = data.scheme
            val path = data.path?.lowercase() ?: ""
            val isVideo = path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".webm") ||
                    path.endsWith(".avi") || path.endsWith(".mov") || path.endsWith(".3gp") ||
                    path.endsWith(".flv") || path.endsWith(".ts") ||
                    (scheme == "content" && isVideoContentUri(context, data))

            return if (isVideo) VideoThumbnailFetcher(data, options, context) else null
        }

        private fun isVideoContentUri(context: Context, uri: Uri): Boolean {
            return try {
                val type = context.contentResolver.getType(uri)
                type?.startsWith("video/") == true || uri.toString().contains("video")
            } catch (e: Exception) {
                false
            }
        }
    }
}
