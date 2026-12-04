package com.clean.files.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.Coil
import coil.request.ImageRequest
import com.clean.files.R
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.ui.MainActivity

/**
 * Clean Files Home Screen Music Player AppWidget.
 * Features:
 * - Real-time Track Title, Artist, and High-Res Album Artwork
 * - Direct Song click redirects straight to Now Playing full-screen Online Stream
 * - Resumes paused playback instantly upon pressing Play
 * - Skip Next and Previous song controls directly from the home screen
 */
class CleanFilesMusicWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_WIDGET_PLAY_PAUSE = "com.clean.files.widget.PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "com.clean.files.widget.NEXT"
        const val ACTION_WIDGET_PREV = "com.clean.files.widget.PREV"

        fun updateWidgets(context: Context) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context.applicationContext)
                val thisWidget = ComponentName(context.applicationContext, CleanFilesMusicWidgetProvider::class.java)
                val allWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
                if (allWidgetIds != null && allWidgetIds.isNotEmpty()) {
                    val intent = Intent(context.applicationContext, CleanFilesMusicWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, allWidgetIds)
                    }
                    context.applicationContext.sendBroadcast(intent)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_WIDGET_PLAY_PAUSE -> {
                MusicPlayerManager.togglePlayPause(context)
                updateWidgets(context)
                return
            }
            ACTION_WIDGET_NEXT -> {
                MusicPlayerManager.playNextTrack(context)
                updateWidgets(context)
                return
            }
            ACTION_WIDGET_PREV -> {
                MusicPlayerManager.playPreviousTrack(context)
                updateWidgets(context)
                return
            }
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (MusicPlayerManager.currentPlayingTrack == null) {
            MusicPlayerManager.restoreState(context)
        }

        val track = MusicPlayerManager.currentPlayingTrack
        val isPlaying = MusicPlayerManager.isPlaying()

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_music_player)

            val title = track?.name ?: "Clean Files Music"
            val artist = track?.artist ?: "Tap to play"
            views.setTextViewText(R.id.widget_song_title, title)
            views.setTextViewText(R.id.widget_song_artist, artist)

            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            )

            // Click song title/info or artwork -> Redirect to Now Playing full-screen online stream
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                putExtra("EXTRA_OPEN_NOW_PLAYING", true)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                widgetId * 10,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_content_container, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_album_art, openPendingIntent)

            // Previous Button Intent
            val prevIntent = Intent(context, CleanFilesMusicWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_PREV
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                PendingIntent.getBroadcast(
                    context,
                    widgetId * 10 + 1,
                    prevIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            // Play / Pause Button Intent
            val playIntent = Intent(context, CleanFilesMusicWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_PLAY_PAUSE
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                PendingIntent.getBroadcast(
                    context,
                    widgetId * 10 + 2,
                    playIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            // Next Button Intent
            val nextIntent = Intent(context, CleanFilesMusicWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_NEXT
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                PendingIntent.getBroadcast(
                    context,
                    widgetId * 10 + 3,
                    nextIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            // Async Artwork Loading
            val artUrl = track?.albumArtUrl
            if (!artUrl.isNullOrEmpty()) {
                val imageLoader = Coil.imageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(artUrl)
                    .size(160, 160)
                    .target { drawable ->
                        val bitmap = (drawable as? BitmapDrawable)?.bitmap
                        if (bitmap != null) {
                            try {
                                views.setImageViewBitmap(R.id.widget_album_art, bitmap)
                                appWidgetManager.updateAppWidget(widgetId, views)
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                    .build()
                imageLoader.enqueue(request)
            } else {
                views.setImageViewResource(R.id.widget_album_art, R.drawable.ic_music)
            }

            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}
