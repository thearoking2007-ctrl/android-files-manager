package com.clean.files.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionResult
import coil.Coil
import coil.request.ImageRequest
import com.clean.files.FilesApplication
import com.clean.files.R
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.data.model.FileItem
import com.clean.files.ui.MainActivity
import com.clean.files.ui.widget.CleanFilesMusicWidgetProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Foreground Audio Playback Service backed by AndroidX Media3 MediaSessionService.
 * Features:
 * - Persistent notification with rich media controls (Previous, Play/Pause, Next, Close)
 * - Directly opens Now Playing full-screen online stream upon clicking the notification
 * - Supports system music widgets, lock-screen controls, and media buttons
 * - 2-minute pause auto-close: If song is paused and app is in background, automatically stops after 120s
 * - Seamless resume: Pressing start/play from phone widget or media button resumes paused music
 * - Background persistence: Continues playing when user leaves the app or swipes it away
 */
class AudioPlaybackService : MediaSessionService() {

    companion object {
        const val ACTION_PLAY = "com.clean.files.action.PLAY"
        const val ACTION_PAUSE = "com.clean.files.action.PAUSE"
        const val ACTION_NEXT = "com.clean.files.action.NEXT"
        const val ACTION_PREV = "com.clean.files.action.PREV"
        const val ACTION_STOP = "com.clean.files.action.STOP"
        const val ACTION_UPDATE = "com.clean.files.action.UPDATE"

        const val CHANNEL_ID = "clean_files_playback_channel_v5"
        const val NOTIFICATION_ID = 1001
        private const val PAUSE_TIMEOUT_MS = 120_000L // 2 minutes
    }

    private var mediaSession: MediaSession? = null
    private val pauseHandler = Handler(Looper.getMainLooper())
    private var cachedArtworkBitmap: Bitmap? = null
    private var lastArtUrl: String? = null

    private val pauseRunnable = Runnable {
        val player = MusicPlayerManager.getPlayer(this@AudioPlaybackService)
        // Only stop if still paused and app is NOT currently in foreground (active use)
        if (!player.isPlaying && !FilesApplication.isAppInForeground) {
            if (isForegroundServiceStarted) {
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                isForegroundServiceStarted = false
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
            stopSelf()
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                cancelPauseTimer()
            } else {
                if (!FilesApplication.isAppInForeground) {
                    schedulePauseTimer()
                }
            }
        }
    }

    private val playbackListener = object : MusicPlayerManager.PlaybackListener {
        override fun onTrackChanged(track: FileItem?) {
            loadArtworkBitmap(track?.albumArtUrl)
            updateNotification()
            CleanFilesMusicWidgetProvider.updateWidgets(this@AudioPlaybackService)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateNotification()
            CleanFilesMusicWidgetProvider.updateWidgets(this@AudioPlaybackService)
            if (isPlaying) {
                cancelPauseTimer()
            } else {
                if (!FilesApplication.isAppInForeground) {
                    schedulePauseTimer()
                }
            }
        }

        override fun onQueueChanged(queue: List<FileItem>, currentIndex: Int) {
            CleanFilesMusicWidgetProvider.updateWidgets(this@AudioPlaybackService)
        }
    }

    private val foregroundListener = object : FilesApplication.Companion.AppForegroundListener {
        override fun onAppForegroundChanged(isInForeground: Boolean) {
            if (isInForeground) {
                // User is actively using the app -> cancel pause timer, keep everything alive
                cancelPauseTimer()
            } else {
                // App went into background -> if paused, start 2-min auto close countdown
                val player = MusicPlayerManager.getPlayer(this@AudioPlaybackService)
                if (!player.isPlaying) {
                    schedulePauseTimer()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val basePlayer = MusicPlayerManager.getPlayer(this)
        basePlayer.addListener(playerListener)
        MusicPlayerManager.addListener(playbackListener)
        FilesApplication.addForegroundListener(foregroundListener)

        val forwardingPlayer = object : ForwardingPlayer(basePlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_PLAY_PAUSE -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = true
            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                MusicPlayerManager.playNextTrack(this@AudioPlaybackService)
            }

            override fun seekToNextMediaItem() {
                MusicPlayerManager.playNextTrack(this@AudioPlaybackService)
            }

            override fun seekToPrevious() {
                MusicPlayerManager.playPreviousTrack(this@AudioPlaybackService)
            }

            override fun seekToPreviousMediaItem() {
                MusicPlayerManager.playPreviousTrack(this@AudioPlaybackService)
            }
        }

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val connectionResult = super.onConnect(session, controller)
                val availableSessionCommands = connectionResult.availableSessionCommands.buildUpon()
                val availablePlayerCommands = connectionResult.availablePlayerCommands.buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .build()

                return MediaSession.ConnectionResult.accept(
                    availableSessionCommands.build(),
                    availablePlayerCommands
                )
            }

            override fun onPlayerCommandRequest(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                playerCommand: Int
            ): Int {
                when (playerCommand) {
                    Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                        MusicPlayerManager.playNextTrack(this@AudioPlaybackService)
                        return SessionResult.RESULT_SUCCESS
                    }
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                        MusicPlayerManager.playPreviousTrack(this@AudioPlaybackService)
                        return SessionResult.RESULT_SUCCESS
                    }
                    Player.COMMAND_PLAY_PAUSE -> {
                        MusicPlayerManager.togglePlayPause(this@AudioPlaybackService)
                        return SessionResult.RESULT_SUCCESS
                    }
                }
                return super.onPlayerCommandRequest(session, controller, playerCommand)
            }

            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                MusicPlayerManager.resumePlayback(this@AudioPlaybackService)
                val track = MusicPlayerManager.currentPlayingTrack
                val item = if (track != null) {
                    MediaItem.Builder()
                        .setUri(track.uri)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(track.name)
                                .setArtist(track.artist ?: "Unknown Artist")
                                .build()
                        ).build()
                } else {
                    MediaItem.EMPTY
                }
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(listOf(item), 0, 0L)
                )
            }
        }

        val sessionIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            putExtra("EXTRA_OPEN_NOW_PLAYING", true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            sessionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setCallback(callback)
            .setSessionActivity(sessionActivity)
            .build()

        setMediaNotificationProvider(object : MediaNotification.Provider {
            override fun createNotification(
                mediaSession: MediaSession,
                customLayout: ImmutableList<CommandButton>,
                actionFactory: MediaNotification.ActionFactory,
                onNotificationChangedCallback: MediaNotification.Provider.Callback
            ): MediaNotification {
                return MediaNotification(NOTIFICATION_ID, buildNotification())
            }

            override fun handleCustomCommand(
                session: MediaSession,
                action: String,
                extras: Bundle
            ): Boolean = false
        })

        loadArtworkBitmap(MusicPlayerManager.currentPlayingTrack?.albumArtUrl)
        ensureForeground()
    }

    private var isForegroundServiceStarted = false

    private fun ensureForeground() {
        try {
            val notif = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            isForegroundServiceStarted = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            try {
                nm.deleteNotificationChannel("clean_files_playback_channel")
                nm.deleteNotificationChannel("clean_files_playback_channel_v2")
                nm.deleteNotificationChannel("clean_files_playback_channel_v3")
                nm.deleteNotificationChannel("clean_files_playback_channel_v4")
                nm.deleteNotificationChannel("clean_files_music_channel")
            } catch (e: Exception) {}

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Dynamic Island & Music Controls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Live media playback controls and Dynamic Island indicator"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun loadArtworkBitmap(artUrl: String?) {
        if (artUrl.isNullOrEmpty()) {
            cachedArtworkBitmap = null
            lastArtUrl = null
            return
        }
        if (artUrl == lastArtUrl) return
        lastArtUrl = artUrl
        val imageLoader = Coil.imageLoader(this)
        val request = ImageRequest.Builder(this)
            .data(artUrl)
            .size(256, 256)
            .allowHardware(true)
            .target { drawable ->
                cachedArtworkBitmap = (drawable as? BitmapDrawable)?.bitmap
                updateNotification()
            }
            .build()
        imageLoader.enqueue(request)
    }

    private fun buildNotification(): Notification {
        val track = MusicPlayerManager.currentPlayingTrack
        val title = track?.name ?: "Clean Files Music"
        val artist = track?.artist ?: "Playing Audio"
        val isPlaying = MusicPlayerManager.isPlaying()

        val prevIntent = PendingIntent.getService(
            this, 1,
            Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_PREV },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseAction = if (isPlaying) ACTION_PAUSE else ACTION_PLAY
        val playPauseIntent = PendingIntent.getService(
            this, 2,
            Intent(this, AudioPlaybackService::class.java).apply { action = playPauseAction },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextIntent = PendingIntent.getService(
            this, 3,
            Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_NEXT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this, 4,
            Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                putExtra("EXTRA_OPEN_NOW_PLAYING", true)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val mediaStyle = MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
            .setShowCancelButton(true)
            .setCancelButtonIntent(stopIntent)

        mediaSession?.let { ms ->
            try {
                mediaStyle.setMediaSession(ms.sessionCompatToken)
            } catch (t: Throwable) {
                t.printStackTrace()
            }
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music)
            .setContentTitle(title)
            .setContentText(artist)
            .setSubText(track?.album ?: "Clean Files")
            .setContentIntent(contentIntent)
            .setDeleteIntent(stopIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_skip_previous, "Previous", prevIntent)
            .addAction(
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (isPlaying) "Pause" else "Play",
                playPauseIntent
            )
            .addAction(R.drawable.ic_skip_next, "Next", nextIntent)
            .addAction(R.drawable.ic_close, "Close", stopIntent)
            .setStyle(mediaStyle)

        val largeIcon = cachedArtworkBitmap ?: try {
            BitmapFactory.decodeResource(resources, R.drawable.ic_launcher)
        } catch (e: Exception) { null }

        largeIcon?.let {
            builder.setLargeIcon(it)
        }

        return builder.build()
    }

    fun updateNotification() {
        try {
            val notif = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            isForegroundServiceStarted = true
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notif)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun schedulePauseTimer() {
        cancelPauseTimer()
        pauseHandler.postDelayed(pauseRunnable, PAUSE_TIMEOUT_MS)
    }

    private fun cancelPauseTimer() {
        pauseHandler.removeCallbacks(pauseRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        when (intent?.action) {
            ACTION_PAUSE -> {
                val player = MusicPlayerManager.getPlayer(this)
                player.pause()
                updateNotification()
                if (!FilesApplication.isAppInForeground) {
                    schedulePauseTimer()
                }
            }
            ACTION_PLAY -> {
                cancelPauseTimer()
                val player = MusicPlayerManager.getPlayer(this)
                if (!player.isPlaying) {
                    player.play()
                }
                updateNotification()
            }
            ACTION_UPDATE -> {
                cancelPauseTimer()
                updateNotification()
            }
            ACTION_NEXT -> {
                cancelPauseTimer()
                MusicPlayerManager.playNextTrack(this)
                updateNotification()
            }
            ACTION_PREV -> {
                cancelPauseTimer()
                MusicPlayerManager.playPreviousTrack(this)
                updateNotification()
            }
            ACTION_STOP -> {
                cancelPauseTimer()
                val player = MusicPlayerManager.getPlayer(this)
                player.pause()
                if (isForegroundServiceStarted) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    isForegroundServiceStarted = false
                }
                val nm = getSystemService(NotificationManager::class.java)
                nm?.cancel(NOTIFICATION_ID)
                stopSelf()
            }
            Intent.ACTION_MEDIA_BUTTON -> {
                val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                }
                if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (keyEvent.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            cancelPauseTimer()
                            MusicPlayerManager.resumePlayback(this)
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            val player = MusicPlayerManager.getPlayer(this)
                            player.pause()
                            if (!FilesApplication.isAppInForeground) {
                                schedulePauseTimer()
                            }
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                            MusicPlayerManager.togglePlayPause(this)
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            MusicPlayerManager.playNextTrack(this)
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            MusicPlayerManager.playPreviousTrack(this)
                        }
                        KeyEvent.KEYCODE_MEDIA_STOP -> {
                            val player = MusicPlayerManager.getPlayer(this)
                            player.pause()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = MusicPlayerManager.getPlayer(this)
        // If music was stopped/paused when user swiped app away, kill the service immediately
        if (!player.playWhenReady || !player.isPlaying) {
            cancelPauseTimer()
            stopForeground(STOP_FOREGROUND_REMOVE)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIFICATION_ID)
            stopSelf()
        } else {
            // If playing, keep playing in background! If user pauses from notification, 2-min timer will auto close it.
        }
    }

    override fun onDestroy() {
        cancelPauseTimer()
        FilesApplication.removeForegroundListener(foregroundListener)
        MusicPlayerManager.getPlayer(this).removeListener(playerListener)
        MusicPlayerManager.removeListener(playbackListener)
        mediaSession?.run {
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
