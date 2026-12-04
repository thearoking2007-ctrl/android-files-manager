package com.clean.files.core.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import com.clean.files.core.audio.AudioEffectsManager
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.service.AudioPlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Centralized, app-scoped Music Playback Manager.
 * Features:
 * - Persistent background playback via AudioPlaybackService foreground service
 * - WakeLock & WifiLock to guarantee continuous playback without stopping after 2-3 mins
 * - Real-time queue & index management (fixes duplicate song on next click)
 * - Auto-advances to next track on STATE_ENDED
 * - Synchronizes state across Mini Player, Full Sheet, and Notification
 */
enum class RepeatMode {
    OFF,
    ONE,
    ALL
}

object MusicPlayerManager {

    private var exoPlayer: ExoPlayer? = null
    var currentPlayingTrack: FileItem? = null
        private set

    val musicQueue = mutableListOf<FileItem>()
    var currentQueueIndex: Int = 0

    var repeatMode: RepeatMode = RepeatMode.OFF
    var isShuffleEnabled: Boolean = false
    val skippedTrackIds: MutableSet<Long> = java.util.Collections.synchronizedSet(mutableSetOf())

    private var consecutivePlaybackErrors = 0
    private const val MAX_CONSECUTIVE_ERRORS = 3 // 3 strikes before giving up on a song

    // True while a stream resolution coroutine is actively running for the current track.
    // While this is true, ExoPlayer errors are suppressed (the raw YT URL is expected to fail).
    private var isResolvingStream = false

    var currentPlaybackSpeed: Float = 1.0f
        private set

    private var sleepTimerJob: kotlinx.coroutines.Job? = null
    var sleepTimerEndTimestamp: Long = 0L
        private set

    fun toggleRepeatMode(): RepeatMode {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        return repeatMode
    }

    fun toggleShuffle(): Boolean {
        isShuffleEnabled = !isShuffleEnabled
        return isShuffleEnabled
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    interface PlaybackListener {
        fun onTrackChanged(track: FileItem?)
        fun onIsPlayingChanged(isPlaying: Boolean)
        fun onQueueChanged(queue: List<FileItem>, currentIndex: Int)
    }

    private val listeners = mutableListOf<PlaybackListener>()

    fun addListener(listener: PlaybackListener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
            listener.onTrackChanged(currentPlayingTrack)
            listener.onIsPlayingChanged(isPlaying())
            listener.onQueueChanged(musicQueue, currentQueueIndex)
        }
    }

    fun removeListener(listener: PlaybackListener) {
        listeners.remove(listener)
    }

    private fun notifyTrackChanged(track: FileItem?) {
        for (l in listeners.toList()) {
            l.onTrackChanged(track)
        }
        updateAppWidgets()
    }

    private fun notifyIsPlayingChanged(isPlaying: Boolean) {
        for (l in listeners.toList()) {
            l.onIsPlayingChanged(isPlaying)
        }
        updateAppWidgets()
    }

    private fun notifyQueueChanged() {
        for (l in listeners.toList()) {
            l.onQueueChanged(musicQueue, currentQueueIndex)
        }
        updateAppWidgets()
    }

    private fun updateAppWidgets() {
        try {
            com.clean.files.FilesApplication.appContext?.let { ctx ->
                com.clean.files.ui.widget.CleanFilesMusicWidgetProvider.updateWidgets(ctx)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getPlayer(context: Context): ExoPlayer {
        if (exoPlayer == null) {
            val audioAttributes = AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build()

            val httpDataSourceFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip")
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000)
                .setAllowCrossProtocolRedirects(true)

            val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpDataSourceFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

            exoPlayer = ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(mediaSourceFactory)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK) // Keeps CPU & Network alive for online music streams
                .build().apply {
                    playbackParameters = PlaybackParameters(currentPlaybackSpeed)
                    addListener(object : Player.Listener {
                        override fun onAudioSessionIdChanged(audioSessionId: Int) {
                            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId != 0) {
                                AudioEffectsManager.attachToPlayer(context, this@apply)
                            }
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            if (isPlaying) {
                                consecutivePlaybackErrors = 0
                                acquireLocks(context)
                                AudioEffectsManager.attachToPlayer(context, this@apply)
                            } else {
                                releaseLocks()
                            }
                            notifyIsPlayingChanged(isPlaying)
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) {
                                consecutivePlaybackErrors = 0
                                AudioEffectsManager.attachToPlayer(context, this@apply)
                            } else if (playbackState == Player.STATE_ENDED) {
                                if (MusicPlayerManager.repeatMode == RepeatMode.ONE) {
                                    seekTo(0)
                                    play()
                                    return
                                }
                                if (isOfflineTrack(currentPlayingTrack)) {
                                    // Strictly stop after offline music completes! Do not continue to online!
                                    val hasNextOffline = (currentQueueIndex < musicQueue.size - 1) &&
                                            isOfflineTrack(musicQueue[currentQueueIndex + 1])
                                    if (hasNextOffline) {
                                        playNextTrack(context)
                                    } else if (MusicPlayerManager.repeatMode == RepeatMode.ALL && musicQueue.isNotEmpty() && isOfflineTrack(musicQueue.first())) {
                                        currentQueueIndex = 0
                                        playTrackInternal(context, musicQueue[0])
                                    } else {
                                        exoPlayer?.pause()
                                        exoPlayer?.seekTo(0)
                                        notifyIsPlayingChanged(false)
                                    }
                                } else {
                                    // Auto next song for online streaming
                                    playNextTrack(context)
                                }
                            }
                        }

                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            error.printStackTrace()
                            // If we are still resolving the stream URL, ExoPlayer may error on the
                            // raw youtube.com watch URL which was never meant to be played directly.
                            // Suppress this error entirely — the resolve coroutine will handle it.
                            if (isResolvingStream) return

                            val failedTrack = currentPlayingTrack
                            if (failedTrack != null) {
                                val vId = com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(failedTrack.path)
                                    ?: com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(failedTrack.uri.toString())
                                if (vId != null) {
                                    com.clean.files.data.online.echomusic.EchoStreamResolver.clearCacheFor(vId)
                                }
                            }
                            consecutivePlaybackErrors++
                            if (!isOfflineTrack(currentPlayingTrack)) {
                                if (consecutivePlaybackErrors >= MAX_CONSECUTIVE_ERRORS) {
                                    consecutivePlaybackErrors = 0
                                    exoPlayer?.pause()
                                    notifyIsPlayingChanged(false)
                                    Toast.makeText(
                                        context,
                                        "Stream unavailable. Please check your network connection.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    playNextTrack(context)
                                }
                            } else {
                                exoPlayer?.pause()
                                notifyIsPlayingChanged(false)
                            }
                        }
                    })
                }
        }
        return exoPlayer!!
    }

    fun isOfflineTrack(track: FileItem?): Boolean {
        if (track == null) return false
        val p = track.path.lowercase()
        val u = track.uri.toString().lowercase()
        val isOnline = p.startsWith("http://") || p.startsWith("https://") ||
                u.startsWith("http://") || u.startsWith("https://") ||
                track.albumArtUrl?.startsWith("http") == true
        return !isOnline
    }

    fun getPlayerInstance(): ExoPlayer? = exoPlayer

    fun isPlaying(): Boolean = exoPlayer?.isPlaying == true

    /**
     * Plays a track as a NEW context (e.g., tapping a song from Home or Search).
     * Resets the queue to just this track and silently seeds upcoming songs.
     * Matching Echo Music: queue is only replaced on an explicit new-context play.
     */
    fun playTrackWithVibeQueue(context: Context, track: FileItem) {
        musicQueue.clear()
        musicQueue.add(track)
        currentQueueIndex = 0

        playTrackInternal(context, track)
        // Seed queue with similar songs (never force-wipe; just fill from scratch since queue is empty)
        if (!isOfflineTrack(track)) {
            autoQueueSimilarVibe(context, track, forceRefresh = false)
        }
    }

    /**
     * Plays a specific track, optionally setting a new queue.
     * If the track is already in the current queue, only the index advances — the queue
     * is never wiped. This matches Echo Music queue-tap behavior.
     */
    fun playTrack(context: Context, track: FileItem, queue: List<FileItem>? = null) {
        if (queue != null && queue.isNotEmpty()) {
            // Explicit queue supplied (e.g., "Play All" section button) — replace queue
            musicQueue.clear()
            musicQueue.addAll(queue)
            val foundIdx = musicQueue.indexOfFirst { it.id == track.id }
            currentQueueIndex = if (foundIdx >= 0) foundIdx else 0
        } else {
            // No explicit queue: if track already in queue, just advance to it — do NOT wipe.
            val foundIdx = musicQueue.indexOfFirst { it.id == track.id }
            if (foundIdx >= 0) {
                currentQueueIndex = foundIdx
            } else {
                // Track not in queue yet — append and jump to it
                musicQueue.add(track)
                currentQueueIndex = musicQueue.size - 1
            }
        }

        playTrackInternal(context, track)
        // Only try to fill upcoming queue if it's running low; never force-wipe on queue tap
        if (!isOfflineTrack(track)) {
            autoQueueSimilarVibe(context, track, forceRefresh = false)
        }
    }

    fun updateTrackArtwork(trackId: Long, artUrl: String) {
        if (currentPlayingTrack?.id == trackId) {
            currentPlayingTrack?.albumArtUrl = artUrl
            notifyTrackChanged(currentPlayingTrack)
        }
        val queueItem = musicQueue.find { it.id == trackId }
        if (queueItem != null) {
            queueItem.albumArtUrl = artUrl
            notifyQueueChanged()
        }
    }

    private var streamResolveJob: kotlinx.coroutines.Job? = null

    private fun playTrackInternal(context: Context, track: FileItem) {
        // Cancel any in-flight stream resolution for a previous track (do NOT count as error)
        streamResolveJob?.cancel()
        streamResolveJob = null
        isResolvingStream = false

        // Reset error counter on every fresh, intentional play
        consecutivePlaybackErrors = 0

        currentPlayingTrack = track
        PlaylistManager.addRecentlyPlayed(context, track)

        // Check if track needs YouTube Music audio stream resolution
        val isYt = com.clean.files.data.online.echomusic.EchoStreamResolver.isEchoYouTubeTrack(track)
        val isAlreadyResolved = track.uri.toString().contains("googlevideo.com") ||
                (track.uri.toString().startsWith("http") && !track.uri.toString().contains("youtube.com") && !track.uri.toString().contains("youtu.be"))

        if (isYt && !isAlreadyResolved) {
            notifyTrackChanged(track)
            isResolvingStream = true
            streamResolveJob = CoroutineScope(Dispatchers.Main).launch {
                val streamUrl = withContext(Dispatchers.IO) {
                    com.clean.files.data.online.echomusic.EchoStreamResolver.resolveStreamForTrack(track)
                }
                isResolvingStream = false
                if (streamUrl != null && currentPlayingTrack?.id == track.id) {
                    consecutivePlaybackErrors = 0
                    val resolvedTrack = track.copy(uri = Uri.parse(streamUrl))
                    startPlaybackAfterResolution(context, resolvedTrack)
                } else if (streamUrl == null && currentPlayingTrack?.id == track.id) {
                    // Resolution returned null (all tiers exhausted) — only then count as error
                    consecutivePlaybackErrors++
                    if (consecutivePlaybackErrors >= MAX_CONSECUTIVE_ERRORS) {
                        consecutivePlaybackErrors = 0
                        exoPlayer?.pause()
                        notifyIsPlayingChanged(false)
                        Toast.makeText(context, "Unable to stream track. Please check internet connection.", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, "Stream unavailable, trying next song...", Toast.LENGTH_SHORT).show()
                        playNextTrack(context)
                    }
                }
                // If currentPlayingTrack?.id != track.id, user already moved on — silently discard
            }
            return
        }

        startPlaybackAfterResolution(context, track)
    }

    private fun startPlaybackAfterResolution(context: Context, track: FileItem) {
        val player = getPlayer(context)

        val isVideoMp4 = track.category == FileCategory.VIDEO ||
                track.name.endsWith(".mp4", ignoreCase = true)

        // Disable video track so MP4 only decodes audio & conserves battery
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, isVideoMp4)
            .build()

        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(track.name)
            .setArtist(track.artist ?: "Unknown Artist")
            .setAlbumTitle(track.album ?: "Music")
            .setArtworkUri(if (!track.albumArtUrl.isNullOrEmpty()) Uri.parse(track.albumArtUrl) else null)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(track.uri)
            .setMediaMetadata(mediaMetadata)
            .build()

        player.setMediaItem(mediaItem)
        player.prepare()
        player.play()

        // Start Foreground Service so Android NEVER kills background playback
        try {
            val serviceIntent = Intent(context.applicationContext, AudioPlaybackService::class.java).apply {
                action = AudioPlaybackService.ACTION_UPDATE
            }
            ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Asynchronously resolve original online high-res thumbnail if missing
        if (track.albumArtUrl.isNullOrEmpty()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val vId = com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(track.path)
                    val resolvedArt = if (vId != null) {
                        "https://i.ytimg.com/vi/$vId/hqdefault.jpg"
                    } else {
                        com.clean.files.data.online.echomusic.EchoYouTubeClient.search(track.name).tracks.firstOrNull()?.albumArtUrl
                    }
                    if (!resolvedArt.isNullOrEmpty() && currentPlayingTrack?.id == track.id) {
                        track.albumArtUrl = resolvedArt
                        withContext(Dispatchers.Main) {
                            updateTrackArtwork(track.id, resolvedArt)
                            saveState(context)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        notifyTrackChanged(track)
        notifyQueueChanged()
        saveState(context)
        // Silently refill upcoming queue when running low — never wipe existing entries
        if (!isOfflineTrack(track)) {
            autoQueueSimilarVibe(context, track, forceRefresh = false)
        }
    }

    fun playNextTrack(context: Context) {
        if (currentPlayingTrack == null) {
            restoreState(context)
        }
        currentPlayingTrack?.let { skippedTrackIds.add(it.id) }
        if (musicQueue.isEmpty()) return

        if (isOfflineTrack(currentPlayingTrack)) {
            if (currentQueueIndex < musicQueue.size - 1) {
                val nextTrack = musicQueue[currentQueueIndex + 1]
                if (isOfflineTrack(nextTrack)) {
                    currentQueueIndex++
                    playTrackInternal(context, nextTrack)
                    return
                }
            }
            // Offline track complete: strictly stop and never continue to online
            exoPlayer?.pause()
            exoPlayer?.seekTo(0)
            notifyIsPlayingChanged(false)
            return
        }

        if (musicQueue.size == 1) {
            val current = currentPlayingTrack ?: musicQueue.first()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val vId = com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(current.path)
                        ?: com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(current.uri.toString())
                    val similar = if (vId != null) {
                        com.clean.files.data.online.echomusic.EchoYouTubeClient.getRadioQueue(vId)
                    } else {
                        com.clean.files.data.online.echomusic.EchoMusicRepository().getRadioTracks(current)
                    }
                    withContext(Dispatchers.Main) {
                        if (similar.isNotEmpty()) {
                            synchronized(musicQueue) {
                                for (s in similar) {
                                    if (!musicQueue.any { it.name.equals(s.name, ignoreCase = true) }) {
                                        musicQueue.add(s)
                                    }
                                }
                            }
                            if (musicQueue.size > 1) {
                                currentQueueIndex = 1
                                playTrackInternal(context, musicQueue[1])
                                return@withContext
                            }
                        }
                        playTrackInternal(context, current)
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        playTrackInternal(context, current)
                    }
                }
            }
            return
        }

        if (isShuffleEnabled && musicQueue.size > 1) {
            val candidates = musicQueue.indices.filter { it != currentQueueIndex }
            if (candidates.isNotEmpty()) {
                currentQueueIndex = candidates.random()
                playTrackInternal(context, musicQueue[currentQueueIndex])
                // autoQueueSimilarVibe is already triggered inside startPlaybackAfterResolution
                return
            }
        }

        if (currentQueueIndex < musicQueue.size - 1) {
            currentQueueIndex++
        } else {
            if (repeatMode == RepeatMode.ALL || !isOfflineTrack(currentPlayingTrack)) {
                currentQueueIndex = 0 // Loop back
            } else {
                exoPlayer?.pause()
                exoPlayer?.seekTo(0)
                notifyIsPlayingChanged(false)
                return
            }
        }
        playTrackInternal(context, musicQueue[currentQueueIndex])
        // autoQueueSimilarVibe is already triggered inside startPlaybackAfterResolution
    }

    fun playPreviousTrack(context: Context) {
        if (currentPlayingTrack == null) {
            restoreState(context)
        }
        if (musicQueue.isEmpty()) return

        if (isShuffleEnabled && musicQueue.size > 1) {
            val candidates = musicQueue.indices.filter { it != currentQueueIndex }
            if (candidates.isNotEmpty()) {
                currentQueueIndex = candidates.random()
                playTrackInternal(context, musicQueue[currentQueueIndex])
                return
            }
        }

        if (currentQueueIndex > 0) {
            currentQueueIndex--
        } else {
            currentQueueIndex = musicQueue.size - 1
        }
        playTrackInternal(context, musicQueue[currentQueueIndex])
    }

    fun resumePlayback(context: Context) {
        if (currentPlayingTrack == null) {
            restoreState(context)
        }
        val player = getPlayer(context)
        if (currentPlayingTrack != null) {
            if (player.playbackState == Player.STATE_IDLE || player.currentMediaItem == null) {
                playTrackInternal(context, currentPlayingTrack!!)
            } else {
                player.play()
                try {
                    val serviceIntent = Intent(context.applicationContext, AudioPlaybackService::class.java).apply {
                        action = AudioPlaybackService.ACTION_UPDATE
                    }
                    ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun togglePlayPause(context: Context) {
        if (currentPlayingTrack == null) {
            restoreState(context)
        }
        val player = getPlayer(context)
        if (player.isPlaying) {
            player.pause()
            try {
                val serviceIntent = Intent(context.applicationContext, AudioPlaybackService::class.java).apply {
                    action = AudioPlaybackService.ACTION_PAUSE
                }
                ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else {
            resumePlayback(context)
        }
    }

    fun addToQueue(context: Context, track: FileItem) {
        if (!musicQueue.any { it.id == track.id }) {
            musicQueue.add(track)
            notifyQueueChanged()
            Toast.makeText(context, "Added to queue: ${track.name}", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Already in queue", Toast.LENGTH_SHORT).show()
        }
    }

    fun playNext(context: Context, track: FileItem) {
        val insertIndex = (currentQueueIndex + 1).coerceAtMost(musicQueue.size)
        musicQueue.add(insertIndex, track)
        notifyQueueChanged()
        Toast.makeText(context, "Playing next: ${track.name}", Toast.LENGTH_SHORT).show()
    }

    fun removeFromQueue(context: Context, trackId: Long) {
        synchronized(musicQueue) {
            val idx = musicQueue.indexOfFirst { it.id == trackId }
            if (idx >= 0) {
                musicQueue.removeAt(idx)
                if (currentQueueIndex >= musicQueue.size) {
                    currentQueueIndex = (musicQueue.size - 1).coerceAtLeast(0)
                }
            }
        }
        notifyQueueChanged()
        saveState(context)
        Toast.makeText(context, "Removed from queue", Toast.LENGTH_SHORT).show()
    }

    fun updateQueue(modified: List<FileItem>) {
        musicQueue.clear()
        musicQueue.addAll(modified)
        currentQueueIndex = musicQueue.indexOfFirst { it.id == currentPlayingTrack?.id }.coerceAtLeast(0)
        notifyQueueChanged()
    }

    /**
     * Drag-and-drop / reorder queue item matching Echo Music Queue reordering.
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        synchronized(musicQueue) {
            if (fromIndex in musicQueue.indices && toIndex in musicQueue.indices && fromIndex != toIndex) {
                val item = musicQueue.removeAt(fromIndex)
                musicQueue.add(toIndex, item)
                currentQueueIndex = musicQueue.indexOfFirst { it.id == currentPlayingTrack?.id }.coerceAtLeast(0)
            }
        }
        notifyQueueChanged()
    }

    /**
     * Clear upcoming queue matching Echo Music clear_queue action.
     */
    fun clearUpcomingQueue(context: Context) {
        synchronized(musicQueue) {
            if (currentQueueIndex in musicQueue.indices) {
                val current = musicQueue[currentQueueIndex]
                musicQueue.clear()
                musicQueue.add(current)
                currentQueueIndex = 0
            } else {
                musicQueue.clear()
                currentQueueIndex = 0
            }
        }
        notifyQueueChanged()
        saveState(context)
        Toast.makeText(context, "Queue cleared", Toast.LENGTH_SHORT).show()
    }

    /**
     * Playback speed control (0.5x, 0.75x, 1.0x, 1.25x, 1.5x, 2.0x).
     */
    fun setPlaybackSpeed(speed: Float) {
        currentPlaybackSpeed = speed
        exoPlayer?.playbackParameters = PlaybackParameters(speed)
    }

    /**
     * Sleep Timer matching Echo Music (15m, 30m, 45m, 60m).
     */
    fun startSleepTimer(minutes: Int, onFinish: (() -> Unit)? = null) {
        cancelSleepTimer()
        if (minutes <= 0) return
        sleepTimerEndTimestamp = System.currentTimeMillis() + (minutes * 60 * 1000L)
        sleepTimerJob = CoroutineScope(Dispatchers.Default).launch {
            delay(minutes * 60 * 1000L)
            val action = {
                exoPlayer?.pause()
                notifyIsPlayingChanged(false)
                sleepTimerEndTimestamp = 0L
                onFinish?.invoke()
            }
            try {
                val looper = Looper.getMainLooper()
                if (looper != null && Looper.myLooper() != looper) {
                    Handler(looper).post {
                        try { action() } catch (e: Exception) { e.printStackTrace() }
                    }
                } else {
                    action()
                }
            } catch (_: Throwable) {
                try { action() } catch (e: Exception) { e.printStackTrace() }
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerEndTimestamp = 0L
    }

    fun isSleepTimerActive(): Boolean = sleepTimerEndTimestamp > System.currentTimeMillis()

    private fun acquireLocks(context: Context) {
        try {
            if (wakeLock == null) {
                val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CleanFiles:MusicWakeLock")
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L) // 4 hours max
            }

            if (wifiLock == null) {
                val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifiLock = wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "CleanFiles:MusicWifiLock")
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun triggerAutoQueueIfNeeded(context: Context) {
        val track = currentPlayingTrack ?: return
        autoQueueSimilarVibe(context, track)
    }

    /**
     * Silently seeds the upcoming queue with radio-style similar tracks.
     * Matching Echo Music behavior:
     * - NEVER wipes the existing queue entries (songs user added or previously queued).
     * - Only appends new songs when fewer than 3 remain after the current index.
     * - forceRefresh=true is reserved for explicit "Start Radio" user actions only.
     */
    fun autoQueueSimilarVibe(context: Context, track: FileItem, forceRefresh: Boolean = false) {
        if (isOfflineTrack(track)) return // Never auto-queue online songs when playing offline!

        val remainingInQueue = synchronized(musicQueue) {
            musicQueue.size - 1 - currentQueueIndex
        }
        // Only seed if queue is running low (< 3 upcoming) or explicitly forced by user
        if (!forceRefresh && remainingInQueue >= 3) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Use Echo Music Radio queue powered by InnerTube `next` endpoint with playlistId RDAMVM
                val vId = com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(track.path)
                    ?: com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(track.uri.toString())
                val similar = if (vId != null) {
                    com.clean.files.data.online.echomusic.EchoYouTubeClient.getRadioQueue(vId)
                } else {
                    com.clean.files.data.online.echomusic.EchoMusicRepository().getRadioTracks(track)
                }

                if (similar.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        synchronized(musicQueue) {
                            if (forceRefresh) {
                                // Explicit user "Start Radio" — clear upcoming and start fresh
                                while (musicQueue.size > currentQueueIndex + 1) {
                                    musicQueue.removeAt(musicQueue.size - 1)
                                }
                            }
                            for (s in similar) {
                                // Strictly reject same song
                                if (s.id == track.id || s.name.equals(track.name, ignoreCase = true)) continue
                                // Append only if not already anywhere in the remaining queue
                                val alreadyQueued = musicQueue.any {
                                    it.name.equals(s.name, ignoreCase = true) ||
                                    (it.path.isNotBlank() && it.path == s.path)
                                }
                                if (!alreadyQueued) {
                                    musicQueue.add(s)
                                }
                            }
                        }
                        notifyQueueChanged()
                        saveState(context)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun saveState(context: Context) {
        val track = currentPlayingTrack ?: return
        val pos = exoPlayer?.currentPosition ?: 0L
        val prefs = context.getSharedPreferences("music_resume_prefs", Context.MODE_PRIVATE)

        val queueJson = try {
            val array = org.json.JSONArray()
            synchronized(musicQueue) {
                for (item in musicQueue.take(100)) {
                    val obj = org.json.JSONObject().apply {
                        put("id", item.id)
                        put("uri", item.uri.toString())
                        put("name", item.name)
                        put("path", item.path)
                        put("size", item.size)
                        put("dateModified", item.dateModified)
                        put("mimeType", item.mimeType)
                        put("durationMs", item.durationMs)
                        put("artist", item.artist ?: "")
                        put("album", item.album ?: "")
                        put("category", item.category.name)
                        put("albumArtUrl", item.albumArtUrl ?: "")
                    }
                    array.put(obj)
                }
            }
            array.toString()
        } catch (e: Exception) {
            null
        }

        prefs.edit()
            .putLong("KEY_TRACK_ID", track.id)
            .putString("KEY_TRACK_NAME", track.name)
            .putString("KEY_TRACK_ARTIST", track.artist)
            .putString("KEY_TRACK_ALBUM", track.album)
            .putString("KEY_TRACK_URI", track.uri.toString())
            .putString("KEY_TRACK_PATH", track.path)
            .putString("KEY_TRACK_ART_URL", track.albumArtUrl)
            .putLong("KEY_TRACK_DURATION", track.durationMs)
            .putLong("KEY_TRACK_POSITION", pos)
            .putString("KEY_TRACK_MIME", track.mimeType)
            .putString("KEY_TRACK_CATEGORY", track.category.name)
            .putInt("KEY_QUEUE_INDEX", currentQueueIndex)
            .apply {
                if (queueJson != null) {
                    putString("KEY_QUEUE_JSON", queueJson)
                }
            }
            .apply()
    }

    fun restoreState(context: Context) {
        // If already playing or track already loaded in memory, do not disrupt!
        if (currentPlayingTrack != null) {
            notifyTrackChanged(currentPlayingTrack)
            notifyIsPlayingChanged(isPlaying())
            notifyQueueChanged()
            return
        }

        val prefs = context.getSharedPreferences("music_resume_prefs", Context.MODE_PRIVATE)
        val uriStr = prefs.getString("KEY_TRACK_URI", null) ?: return
        val trackId = prefs.getLong("KEY_TRACK_ID", 0L)
        val trackName = prefs.getString("KEY_TRACK_NAME", "Music") ?: "Music"
        val artist = prefs.getString("KEY_TRACK_ARTIST", null)
        val album = prefs.getString("KEY_TRACK_ALBUM", null)
        val path = prefs.getString("KEY_TRACK_PATH", uriStr) ?: uriStr
        val artUrl = prefs.getString("KEY_TRACK_ART_URL", null)
        val duration = prefs.getLong("KEY_TRACK_DURATION", 0L)
        val savedPos = prefs.getLong("KEY_TRACK_POSITION", 0L)
        val mime = prefs.getString("KEY_TRACK_MIME", "audio/mp4") ?: "audio/mp4"
        val catName = prefs.getString("KEY_TRACK_CATEGORY", "AUDIO") ?: "AUDIO"
        val cat = try { FileCategory.valueOf(catName) } catch (e: Exception) { FileCategory.AUDIO }
        val savedQueueIndex = prefs.getInt("KEY_QUEUE_INDEX", 0)
        val queueJson = prefs.getString("KEY_QUEUE_JSON", null)

        val restoredTrack = FileItem(
            id = trackId,
            uri = Uri.parse(uriStr),
            name = trackName,
            path = path,
            size = 0L,
            dateModified = 0L,
            mimeType = mime,
            isDirectory = false,
            durationMs = duration,
            artist = artist,
            album = album,
            category = cat,
            albumArtUrl = artUrl
        )

        synchronized(musicQueue) {
            musicQueue.clear()

            // Restore entire queue from JSON
            if (!queueJson.isNullOrEmpty()) {
                try {
                    val array = org.json.JSONArray(queueJson)
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val qUri = obj.optString("uri", "")
                        val qCat = try { FileCategory.valueOf(obj.optString("category", "AUDIO")) } catch (e: Exception) { FileCategory.AUDIO }
                        val item = FileItem(
                            id = obj.optLong("id", 0L),
                            uri = Uri.parse(qUri),
                            name = obj.optString("name", "Music"),
                            path = obj.optString("path", qUri),
                            size = obj.optLong("size", 0L),
                            dateModified = obj.optLong("dateModified", 0L),
                            mimeType = obj.optString("mimeType", "audio/mp4"),
                            isDirectory = false,
                            durationMs = obj.optLong("durationMs", 0L),
                            artist = obj.optString("artist", "").ifEmpty { null },
                            album = obj.optString("album", "").ifEmpty { null },
                            category = qCat,
                            albumArtUrl = obj.optString("albumArtUrl", "").ifEmpty { null }
                        )
                        musicQueue.add(item)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // Ensure active track is in the queue
            if (musicQueue.isEmpty()) {
                musicQueue.add(restoredTrack)
                currentQueueIndex = 0
            } else {
                val foundIdx = musicQueue.indexOfFirst { it.id == restoredTrack.id }
                currentQueueIndex = if (foundIdx >= 0) foundIdx else savedQueueIndex.coerceIn(0, musicQueue.size - 1)
            }
        }

        currentPlayingTrack = musicQueue.getOrNull(currentQueueIndex) ?: restoredTrack

        val player = getPlayer(context)
        val mediaItem = MediaItem.fromUri(currentPlayingTrack!!.uri)
        player.setMediaItem(mediaItem)
        player.prepare()
        player.seekTo(savedPos)
        player.playWhenReady = false

        notifyTrackChanged(currentPlayingTrack)
        notifyIsPlayingChanged(false)
        notifyQueueChanged()

        // Populate upcoming queue if queue was single track
        if (musicQueue.size <= 2 && !isOfflineTrack(currentPlayingTrack)) {
            autoQueueSimilarVibe(context, currentPlayingTrack!!)
        }
    }
}
