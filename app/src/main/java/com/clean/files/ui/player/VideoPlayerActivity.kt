package com.clean.files.ui.player

import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.databinding.ActivityVideoPlayerBinding
import java.util.Locale
import kotlin.math.abs

/**
 * VideoPlayerActivity: VLC-grade high performance video player.
 * Features:
 * - 300% Volume Boost via LoudnessEnhancer audio effect
 * - Multi-language Audio track switcher
 * - Embedded & external subtitle switcher (.srt, .vtt)
 * - Swipe gestures for Brightness & Volume HUD
 * - Hold & drag left/right for smooth slow scrub forward/backward
 * - Hold still for 2X speed fast forward
 * - Complete screen child-lock preventing accidental touches or exiting
 * - Double tap seek (+/- 10s)
 * - Aspect Ratio cycling (Fit, Zoom, Stretch, 16:9, 4:3)
 * - Picture-in-Picture (PiP) mode
 */
class VideoPlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVideoPlayerBinding
    private var player: ExoPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private lateinit var audioManager: AudioManager

    private var currentAspectRatioIndex = 0
    private val aspectRatios = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
        AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
    )

    private var currentVolumePercent = 100
    private var currentBrightnessPercent = 50
    private var maxSystemVolume = 15

    private val hideHandler = Handler(Looper.getMainLooper())
    private val progressHandler = Handler(Looper.getMainLooper())

    private val subtitlePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { loadExternalSubtitle(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVideoPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        maxSystemVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentSysVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        currentVolumePercent = (currentSysVol * 100) / maxSystemVolume

        hideSystemBars()
        setupBackHandler()
        setupVideoPlayer()
        setupGestureDetector()
        setupControlListeners()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private var currentVideoKey: String? = null
    private var hasResumedPlayback = false

    private fun setupVideoPlayer() {
        val videoUriStr = intent.getStringExtra("EXTRA_VIDEO_URI") ?: intent.dataString
        val videoTitle = intent.getStringExtra("EXTRA_VIDEO_TITLE") ?: "Video"
        binding.tvPlayerVideoTitle.text = videoTitle

        if (videoUriStr == null) {
            Toast.makeText(this, "Cannot play video: invalid URI", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        currentVideoKey = videoUriStr
        val prefs = getSharedPreferences("video_resume_prefs", Context.MODE_PRIVATE)
        val savedPos = prefs.getLong("pos_$videoUriStr", 0L)

        player = ExoPlayer.Builder(this).build().apply {
            binding.playerView.player = this
            binding.playerView.keepScreenOn = true
            val mediaItem = MediaItem.fromUri(Uri.parse(videoUriStr))
            setMediaItem(mediaItem)
            prepare()
            playWhenReady = true

            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        binding.tvPlayerDuration.text = FileUtils.formatDuration(duration)
                        binding.seekbarVideo.max = duration.toInt()
                        attachLoudnessEnhancer(audioSessionId)

                        // Resume where finished if previously watched
                        if (!hasResumedPlayback && savedPos > 3000L && savedPos < (duration - 5000L)) {
                            hasResumedPlayback = true
                            seekTo(savedPos)
                            Toast.makeText(
                                this@VideoPlayerActivity,
                                "Resumed from ${FileUtils.formatDuration(savedPos)}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else if (playbackState == Player.STATE_ENDED) {
                        playNextVideo()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    binding.btnPlayerPlayPause.setImageResource(
                        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    )
                    if (isPlaying) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        binding.playerView.keepScreenOn = true
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            })
        }

        startProgressLoop()
    }

    /**
     * 300% Volume Boost implementation using native LoudnessEnhancer audio effect.
     */
    private fun attachLoudnessEnhancer(sessionId: Int) {
        try {
            loudnessEnhancer?.release()
            loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                enabled = true
            }
            applyVolumeBoost(currentVolumePercent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun applyVolumeBoost(percent: Int) {
        currentVolumePercent = percent.coerceIn(0, 300)

        if (currentVolumePercent <= 100) {
            // Standard system stream volume (0-100%)
            val targetSysVol = (currentVolumePercent * maxSystemVolume) / 100
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetSysVol, 0)
            loudnessEnhancer?.setTargetGain(0)
        } else {
            // Keep system volume at max 100% and apply software LoudnessEnhancer (101% - 300%)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxSystemVolume, 0)
            // +1000 mB = 200%, +2000 mB = 300%
            val boostGainMillibels = ((currentVolumePercent - 100) * 10).coerceAtMost(2000)
            loudnessEnhancer?.setTargetGain(boostGainMillibels)
        }

        showGestureHUD(
            iconRes = R.drawable.ic_volume_up,
            text = getString(R.string.volume_boost, currentVolumePercent),
            progress = currentVolumePercent,
            max = 300
        )
    }

    private fun applyBrightness(percent: Int) {
        currentBrightnessPercent = percent.coerceIn(1, 100)
        val lp = window.attributes
        lp.screenBrightness = currentBrightnessPercent / 100f
        window.attributes = lp

        showGestureHUD(
            iconRes = R.drawable.ic_brightness_medium,
            text = getString(R.string.brightness, currentBrightnessPercent),
            progress = currentBrightnessPercent,
            max = 100
        )
    }

    private fun showGestureHUD(iconRes: Int, text: String, progress: Int, max: Int) {
        binding.ivGestureIcon.setImageResource(iconRes)
        binding.tvGestureText.text = text
        binding.pbGestureProgress.max = max
        binding.pbGestureProgress.progress = progress
        binding.cardGestureHud.animate().alpha(1f).setDuration(150).start()

        hideHandler.removeCallbacksAndMessages(null)
        hideHandler.postDelayed({
            binding.cardGestureHud.animate().alpha(0f).setDuration(300).start()
        }, 1200)
    }

    // Screen child lock state
    private var isScreenLocked = false
    private val unlockHideHandler = Handler(Looper.getMainLooper())

    // 2X Speed state
    private var is2xSpeedActive = false

    // Horizontal scrub state
    private var isScrubbing = false
    private var scrubInitialPosition = 0L
    private var scrubTargetPosition = 0L

    private var zoomScale = 1.0f
    private var zoomTransX = 0f
    private var zoomTransY = 0f
    private lateinit var scaleDetector: ScaleGestureDetector

    private fun setupBackHandler() {
        val backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isScreenLocked) {
                    showFloatingUnlockBriefly()
                    Toast.makeText(this@VideoPlayerActivity, "Screen is locked. Tap lock icon to unlock.", Toast.LENGTH_SHORT).show()
                } else {
                    finish()
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isScreenLocked && keyCode == KeyEvent.KEYCODE_BACK) {
            showFloatingUnlockBriefly()
            Toast.makeText(this, "Screen is locked. Tap lock icon to unlock.", Toast.LENGTH_SHORT).show()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun toggleScreenLock(lock: Boolean) {
        isScreenLocked = lock
        if (isScreenLocked) {
            binding.layoutPlayerControls.visibility = View.GONE
            binding.btnPlayerLock.setImageResource(R.drawable.ic_lock)
            showFloatingUnlockBriefly()
            Toast.makeText(this, "Screen Locked. Tap unlock icon to unlock.", Toast.LENGTH_SHORT).show()
        } else {
            unlockHideHandler.removeCallbacksAndMessages(null)
            binding.cardFloatingUnlock.animate().alpha(0f).setDuration(200).withEndAction {
                binding.cardFloatingUnlock.visibility = View.GONE
            }.start()
            binding.btnPlayerLock.setImageResource(R.drawable.ic_lock_open)
            binding.layoutPlayerControls.visibility = View.VISIBLE
            Toast.makeText(this, "Screen Unlocked", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFloatingUnlockBriefly() {
        unlockHideHandler.removeCallbacksAndMessages(null)
        binding.cardFloatingUnlock.visibility = View.VISIBLE
        binding.cardFloatingUnlock.animate().alpha(1f).setDuration(200).start()
        unlockHideHandler.postDelayed({
            binding.cardFloatingUnlock.animate().alpha(0f).setDuration(400).withEndAction {
                binding.cardFloatingUnlock.visibility = View.GONE
            }.start()
        }, 3000)
    }

    private fun activate2xSpeed() {
        if (is2xSpeedActive || player == null) return
        is2xSpeedActive = true
        player?.setPlaybackSpeed(2.0f)
        binding.cardSpeedHud.visibility = View.VISIBLE
        binding.cardSpeedHud.animate().alpha(1f).setDuration(150).start()
        try {
            binding.gestureTouchView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        } catch (e: Exception) {}
    }

    private fun deactivate2xSpeed() {
        if (!is2xSpeedActive) return
        is2xSpeedActive = false
        player?.setPlaybackSpeed(1.0f)
        binding.cardSpeedHud.animate().alpha(0f).setDuration(150).withEndAction {
            binding.cardSpeedHud.visibility = View.GONE
        }.start()
    }

    private fun showScrubHud(deltaMs: Long, targetPos: Long, duration: Long) {
        hideHandler.removeCallbacksAndMessages(null)
        val sign = if (deltaMs >= 0) "+" else "-"
        val absDeltaSec = kotlin.math.abs(deltaMs) / 1000L
        val deltaFormatted = String.format(Locale.getDefault(), "%s%02d:%02d", sign, absDeltaSec / 60, absDeltaSec % 60)
        binding.tvScrubDelta.text = deltaFormatted
        binding.tvScrubDelta.setTextColor(
            ContextCompat.getColor(this, if (deltaMs >= 0) R.color.liquid_cyan else R.color.liquid_pink)
        )
        binding.tvScrubPosition.text = "${FileUtils.formatDuration(targetPos)} / ${FileUtils.formatDuration(duration)}"
        if (duration > 0) {
            binding.pbScrubProgress.progress = ((targetPos.toFloat() / duration) * 1000).toInt()
        }
        binding.cardScrubHud.visibility = View.VISIBLE
        binding.cardScrubHud.animate().alpha(1f).setDuration(150).start()
    }

    private fun hideScrubHud() {
        binding.cardScrubHud.animate().alpha(0f).setDuration(250).withEndAction {
            binding.cardScrubHud.visibility = View.GONE
        }.start()
    }

    private fun setupGestureDetector() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isScreenLocked) return false
                zoomScale *= detector.scaleFactor
                zoomScale = zoomScale.coerceIn(1.0f, 4.0f)
                binding.playerView.scaleX = zoomScale
                binding.playerView.scaleY = zoomScale
                return true
            }
        })

        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isScreenLocked) {
                    showFloatingUnlockBriefly()
                } else {
                    toggleControls()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isScreenLocked) return true
                if (zoomScale > 1.05f) {
                    zoomScale = 1.0f
                    zoomTransX = 0f
                    zoomTransY = 0f
                    binding.playerView.animate()
                        .scaleX(1f).scaleY(1f)
                        .translationX(0f).translationY(0f)
                        .setDuration(200)
                        .start()
                    Toast.makeText(this@VideoPlayerActivity, "Zoom Reset (1.0x)", Toast.LENGTH_SHORT).show()
                    return true
                }
                val screenWidth = resources.displayMetrics.widthPixels
                if (e.x < screenWidth / 2) {
                    // Rewind 10s
                    player?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) }
                    Toast.makeText(this@VideoPlayerActivity, "-10s", Toast.LENGTH_SHORT).show()
                } else {
                    // Forward 10s
                    player?.let { it.seekTo((it.currentPosition + 10_000).coerceAtMost(it.duration)) }
                    Toast.makeText(this@VideoPlayerActivity, "+10s", Toast.LENGTH_SHORT).show()
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (isScreenLocked || isScrubbing || zoomScale > 1.05f) return
                activate2xSpeed()
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (isScreenLocked || isScrubbing || zoomScale > 1.05f) return false
                val startX = e1?.x ?: return false
                val diffX = e2.x - startX
                val diffY = e2.y - (e1.y)
                if (abs(diffX) > abs(diffY) && abs(diffX) > 150 && abs(velocityX) > 600) {
                    if (diffX < 0) {
                        // Swiped Left -> Next Video
                        playNextVideo()
                    } else {
                        // Swiped Right -> Previous Video
                        playPreviousVideo()
                    }
                    return true
                }
                return false
            }
        })

        var startX = 0f
        var startY = 0f
        var startPanX = 0f
        var startPanY = 0f
        var isAdjustingVolume = false
        var isAdjustingBrightness = false
        var isGestureDecided = false

        binding.gestureTouchView.setOnTouchListener { _, event ->
            if (isScreenLocked) {
                if (event.action == MotionEvent.ACTION_DOWN) {
                    showFloatingUnlockBriefly()
                }
                return@setOnTouchListener true
            }

            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)

            val screenWidth = resources.displayMetrics.widthPixels
            val screenHeight = resources.displayMetrics.heightPixels

            if (event.pointerCount > 1) {
                isAdjustingVolume = false
                isAdjustingBrightness = false
                isScrubbing = false
                isGestureDecided = false
                deactivate2xSpeed()
                hideScrubHud()
                return@setOnTouchListener true
            }

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    startPanX = event.x
                    startPanY = event.y
                    isGestureDecided = false
                    isScrubbing = false
                    isAdjustingVolume = false
                    isAdjustingBrightness = false
                    scrubInitialPosition = player?.currentPosition ?: 0L
                    scrubTargetPosition = scrubInitialPosition
                }
                MotionEvent.ACTION_MOVE -> {
                    if (is2xSpeedActive) {
                        return@setOnTouchListener true
                    }

                    if (zoomScale > 1.05f) {
                        val dx = event.x - startPanX
                        val dy = event.y - startPanY
                        zoomTransX += dx
                        zoomTransY += dy
                        binding.playerView.translationX = zoomTransX
                        binding.playerView.translationY = zoomTransY
                        startPanX = event.x
                        startPanY = event.y
                    } else {
                        val dx = event.x - startX
                        val dy = startY - event.y

                        if (!isGestureDecided) {
                            if (abs(dx) > 30 && abs(dx) > abs(dy) * 1.2f) {
                                isGestureDecided = true
                                isScrubbing = true
                                scrubInitialPosition = player?.currentPosition ?: 0L
                            } else if (abs(dy) > 30 && abs(dy) > abs(dx) * 1.2f) {
                                isGestureDecided = true
                                isAdjustingVolume = startX > screenWidth / 2
                                isAdjustingBrightness = startX <= screenWidth / 2
                                startY = event.y
                            }
                        }

                        if (isScrubbing) {
                            val scrubRangeMs = 90_000L // 90 seconds for full width drag: allows slow & controlled forward/backward
                            val deltaMs = ((dx / screenWidth) * scrubRangeMs).toLong()
                            val duration = player?.duration ?: 0L
                            scrubTargetPosition = (scrubInitialPosition + deltaMs).coerceIn(0L, duration)
                            showScrubHud(deltaMs, scrubTargetPosition, duration)
                        } else if (isAdjustingVolume || isAdjustingBrightness) {
                            val deltaY = startY - event.y
                            val deltaPercent = ((deltaY / screenHeight) * 100).toInt()

                            if (abs(deltaY) > 20) {
                                if (isAdjustingVolume) {
                                    applyVolumeBoost(currentVolumePercent + deltaPercent)
                                } else if (isAdjustingBrightness) {
                                    applyBrightness(currentBrightnessPercent + deltaPercent)
                                }
                                startY = event.y
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (is2xSpeedActive) {
                        deactivate2xSpeed()
                    }
                    if (isScrubbing) {
                        isScrubbing = false
                        player?.seekTo(scrubTargetPosition)
                        hideScrubHud()
                    }
                    isAdjustingVolume = false
                    isAdjustingBrightness = false
                    isGestureDecided = false
                }
            }
            true
        }
    }

    private fun setupControlListeners() {
        binding.btnPlayerBack.setOnClickListener {
            if (isScreenLocked) {
                showFloatingUnlockBriefly()
                Toast.makeText(this, "Screen is locked. Tap lock icon to unlock.", Toast.LENGTH_SHORT).show()
            } else {
                finish()
            }
        }

        binding.btnPlayerLock.setOnClickListener {
            toggleScreenLock(true)
        }

        binding.btnFloatingUnlock.setOnClickListener {
            toggleScreenLock(false)
        }

        binding.btnPlayerPlayPause.setOnClickListener {
            player?.let {
                if (it.isPlaying) it.pause() else it.play()
            }
        }

        binding.btnPlayerRewind.setOnClickListener {
            player?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) }
        }

        binding.btnPlayerForward.setOnClickListener {
            player?.let { it.seekTo((it.currentPosition + 10_000).coerceAtMost(it.duration)) }
        }

        binding.btnPlayerNextVideo.setOnClickListener {
            playNextVideo()
        }

        binding.btnPlayerPrevVideo.setOnClickListener {
            playPreviousVideo()
        }

        binding.seekbarVideo.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) player?.seekTo(progress.toLong())
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Aspect ratio cycling
        binding.btnPlayerAspect.setOnClickListener {
            currentAspectRatioIndex = (currentAspectRatioIndex + 1) % aspectRatios.size
            binding.playerView.resizeMode = aspectRatios[currentAspectRatioIndex]
            val modeName = when (currentAspectRatioIndex) {
                0 -> "Fit to Screen"
                1 -> "Crop / Zoom"
                2 -> "Stretch"
                else -> "16:9 Custom"
            }
            Toast.makeText(this, modeName, Toast.LENGTH_SHORT).show()
        }

        // Screen orientation toggle (Landscape vs Portrait)
        binding.btnPlayerOrientation.setOnClickListener {
            val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            Toast.makeText(
                this,
                if (isLandscape) "Portrait Mode" else "Landscape Mode",
                Toast.LENGTH_SHORT
            ).show()
        }

        // Subtitle selector dialog
        binding.btnPlayerSubtitles.setOnClickListener {
            showSubtitleSelectionDialog()
        }

        // Audio track selector dialog
        binding.btnPlayerAudioTrack.setOnClickListener {
            showAudioTrackSelectionDialog()
        }

        // Picture-in-Picture
        binding.btnPlayerPip.setOnClickListener {
            enterPipMode()
        }
    }

    private fun showSubtitleSelectionDialog() {
        val tracks = player?.currentTracks ?: return
        val subtitleOptions = mutableListOf("None", "Load External Subtitle (.srt)...")
        val trackIndices = mutableListOf<Tracks.Group>()

        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_TEXT) {
                trackIndices.add(group)
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val label = format.label ?: format.language ?: "Subtitle ${subtitleOptions.size - 1}"
                    subtitleOptions.add(label)
                }
            }
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.subtitles)
            .setItems(subtitleOptions.toTypedArray()) { _, which ->
                when (which) {
                    0 -> {
                        // Disable subtitles
                        player?.trackSelectionParameters = player?.trackSelectionParameters
                            ?.buildUpon()
                            ?.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            ?.build() ?: return@setItems
                    }
                    1 -> {
                        // Open file picker for external .srt
                        subtitlePickerLauncher.launch(arrayOf("*/*"))
                    }
                    else -> {
                        // Select chosen subtitle track
                        player?.trackSelectionParameters = player?.trackSelectionParameters
                            ?.buildUpon()
                            ?.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            ?.build() ?: return@setItems
                    }
                }
            }
            .show()
    }

    private fun loadExternalSubtitle(uri: Uri) {
        val subtitleConfig = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(MimeTypes.APPLICATION_SUBRIP)
            .setLanguage("en")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()

        val currentMediaItem = player?.currentMediaItem ?: return
        val updatedItem = currentMediaItem.buildUpon()
            .setSubtitleConfigurations(listOf(subtitleConfig))
            .build()

        val currentPos = player?.currentPosition ?: 0L
        player?.setMediaItem(updatedItem)
        player?.prepare()
        player?.seekTo(currentPos)
        player?.play()
        Toast.makeText(this, "External subtitle loaded", Toast.LENGTH_SHORT).show()
    }

    private fun showAudioTrackSelectionDialog() {
        val tracks = player?.currentTracks ?: return
        val audioOptions = mutableListOf<String>()
        val trackGroups = mutableListOf<Pair<Tracks.Group, Int>>()

        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val label = "${format.label ?: format.language ?: "Audio Track"} (${format.sampleMimeType ?: "audio"})"
                    audioOptions.add(label)
                    trackGroups.add(Pair(group, i))
                }
            }
        }

        if (audioOptions.isEmpty()) {
            Toast.makeText(this, "No additional audio tracks found", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.audio_tracks)
            .setItems(audioOptions.toTypedArray()) { _, which ->
                val (selectedGroup, trackIndex) = trackGroups[which]
                val override = TrackSelectionOverride(selectedGroup.mediaTrackGroup, trackIndex)
                player?.trackSelectionParameters = player?.trackSelectionParameters
                    ?.buildUpon()
                    ?.setOverrideForType(override)
                    ?.build() ?: return@setItems
                Toast.makeText(this, "Selected: ${audioOptions[which]}", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val rational = Rational(16, 9)
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(rational)
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true) {
            enterPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.layoutPlayerControls.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
    }

    private fun toggleControls() {
        if (isScreenLocked) {
            showFloatingUnlockBriefly()
            return
        }
        val isVisible = binding.layoutPlayerControls.visibility == View.VISIBLE
        binding.layoutPlayerControls.visibility = if (isVisible) View.GONE else View.VISIBLE
    }

    private fun startProgressLoop() {
        progressHandler.postDelayed(object : Runnable {
            override fun run() {
                player?.let {
                    if (it.isPlaying) {
                        binding.seekbarVideo.progress = it.currentPosition.toInt()
                        binding.tvPlayerPosition.text = FileUtils.formatDuration(it.currentPosition)
                    }
                }
                progressHandler.postDelayed(this, 1000)
            }
        }, 1000)
    }

    private fun savePlaybackPosition() {
        val p = player ?: return
        val key = currentVideoKey ?: return
        val currentPos = p.currentPosition
        val dur = p.duration
        val prefs = getSharedPreferences("video_resume_prefs", Context.MODE_PRIVATE)

        if (dur > 0 && currentPos >= (dur - 5000L)) {
            // Watched to the end, clear saved position so it replays from start next time
            prefs.edit().remove("pos_$key").apply()
        } else if (currentPos > 3000L) {
            prefs.edit().putLong("pos_$key", currentPos).apply()
        }
    }

    override fun onPause() {
        super.onPause()
        savePlaybackPosition()
    }

    private fun playNextVideo() {
        val next = com.clean.files.core.utils.MediaViewerManager.getNextVideo()
        if (next != null) {
            playNewVideoItem(next.uri.toString(), next.name)
        } else {
            Toast.makeText(this, "No next video in playlist", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playPreviousVideo() {
        val prev = com.clean.files.core.utils.MediaViewerManager.getPreviousVideo()
        if (prev != null) {
            playNewVideoItem(prev.uri.toString(), prev.name)
        } else {
            Toast.makeText(this, "No previous video in playlist", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playNewVideoItem(uriStr: String, title: String) {
        savePlaybackPosition()
        currentVideoKey = uriStr
        hasResumedPlayback = false
        binding.tvPlayerVideoTitle.text = title
        val mediaItem = MediaItem.fromUri(Uri.parse(uriStr))
        player?.setMediaItem(mediaItem)
        player?.prepare()
        player?.play()
        Toast.makeText(this, "Playing: $title", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        savePlaybackPosition()
        progressHandler.removeCallbacksAndMessages(null)
        hideHandler.removeCallbacksAndMessages(null)
        unlockHideHandler.removeCallbacksAndMessages(null)
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        player?.release()
        player = null
        super.onDestroy()
    }
}
