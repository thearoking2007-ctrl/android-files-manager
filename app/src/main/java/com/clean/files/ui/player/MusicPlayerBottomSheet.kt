package com.clean.files.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import kotlin.math.roundToInt
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.clean.files.R
import com.clean.files.core.audio.AudioEffectsManager
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.databinding.BottomSheetMusicPlayerBinding
import com.clean.files.databinding.ItemSheetQueueTrackBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import coil.load
import kotlinx.coroutines.launch

class MusicPlayerBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetMusicPlayerBinding? = null
    private val binding get() = _binding!!

    private var player: ExoPlayer? = null
    private var track: FileItem? = null
    private val progressHandler = Handler(Looper.getMainLooper())
    private var isUserTrackingSeek = false

    private val progressRunnable = object : Runnable {
        override fun run() {
            val b = _binding
            val p = player
            if (b != null && p != null && !isUserTrackingSeek) {
                val dur = p.duration
                if (dur > 0) {
                    val pos = p.currentPosition.coerceIn(0L, dur)
                    b.sheetSeekBar.max = dur.toInt()
                    b.sheetSeekBar.progress = pos.toInt()
                    b.sheetTvCurrentTime.text = FileUtils.formatDuration(pos)
                    b.sheetTvTotalTime.text = FileUtils.formatDuration(dur)
                }
            }
            if (_binding != null) {
                progressHandler.postDelayed(this, 500)
            }
        }
    }

    companion object {
        fun newInstance(): MusicPlayerBottomSheet {
            return MusicPlayerBottomSheet()
        }
    }

    fun attachPlayerAndTrack(player: ExoPlayer?, track: FileItem?) {
        this.player = player
        this.track = track
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetMusicPlayerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        // Ensure bottom sheet opens Full Screen as requested
        val bottomDialog = dialog as? BottomSheetDialog ?: return
        val sheetView = bottomDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheetView.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
        val behavior = BottomSheetBehavior.from(sheetView)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
        behavior.isDraggable = true
    }

    private val playbackListener = object : MusicPlayerManager.PlaybackListener {
        override fun onTrackChanged(track: FileItem?) {
            refreshTrackInfo(track)
            updateQueueSection()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _binding?.let { updatePlayPauseButton(isPlaying) }
        }
        override fun onQueueChanged(queue: List<FileItem>, currentIndex: Int) {
            _binding?.let { updateQueueSection() }
        }
    }

    private var queueAdapter: SheetQueueAdapter? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        AudioEffectsManager.init(requireContext())

        if (player == null) {
            player = MusicPlayerManager.getPlayer(requireContext())
        }
        player?.let { p ->
            AudioEffectsManager.attachToPlayer(requireContext(), p)
        }
        if (track == null) {
            track = MusicPlayerManager.currentPlayingTrack
        }
        MusicPlayerManager.addListener(playbackListener)

        setupTrackInfo()
        setupPlaybackControls()
        setupVolumeBooster()
        setupTrebleBoost()
        setupBassBoost()
        setupDolbyVirtualizer()
        setupEqualizerPresets()

        binding.recyclerSheetUpcomingQueue.layoutManager = LinearLayoutManager(context)
        queueAdapter = SheetQueueAdapter(emptyList()) { clickedTrack ->
            context?.let { ctx ->
                MusicPlayerManager.playTrack(ctx, clickedTrack)
            }
        }
        binding.recyclerSheetUpcomingQueue.adapter = queueAdapter

        updateQueueSection()

        progressHandler.post(progressRunnable)
    }

    fun refreshTrackInfo(newTrack: FileItem?) {
        this.track = newTrack
        val t = newTrack ?: return
        _binding?.let { b ->
            b.sheetTrackTitle.text = t.name
            val attribution = com.clean.files.data.online.providers.MusicProvider.getAttribution(t)
            b.sheetTrackArtist.text = "$attribution ${t.artist ?: "Unknown Artist"}"
            b.sheetAlbumArt.imageTintList = null
            b.sheetAlbumArt.setPadding(0, 0, 0, 0)

            if (!t.albumArtUrl.isNullOrEmpty()) {
                b.sheetAlbumArt.load(t.albumArtUrl) {
                    crossfade(true)
                    placeholder(R.drawable.ic_music)
                    error(R.drawable.ic_music)
                }
            } else if (t.category == com.clean.files.data.model.FileCategory.VIDEO || t.name.endsWith(".mp4", ignoreCase = true)) {
                com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(b.sheetAlbumArt, t, 300, 300)
            } else {
                b.sheetAlbumArt.setImageResource(R.drawable.ic_music)
                resolveOnlineArtwork(t)
            }
        }
    }

    private fun resolveOnlineArtwork(item: FileItem) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val vId = com.clean.files.data.online.echomusic.EchoStreamResolver.extractVideoId(item.path)
                val onlineArt = if (vId != null) {
                    "https://i.ytimg.com/vi/$vId/hqdefault.jpg"
                } else {
                    com.clean.files.data.online.echomusic.EchoYouTubeClient.search(item.name).tracks.firstOrNull()?.albumArtUrl
                }
                if (!onlineArt.isNullOrEmpty() && track?.id == item.id) {
                    item.albumArtUrl = onlineArt
                    _binding?.let { b ->
                        b.sheetAlbumArt.imageTintList = null
                        b.sheetAlbumArt.setPadding(0, 0, 0, 0)
                        b.sheetAlbumArt.load(onlineArt) {
                            crossfade(true)
                            placeholder(R.drawable.ic_music)
                            error(R.drawable.ic_music)
                        }
                    }
                    context?.let { ctx ->
                        MusicPlayerManager.updateTrackArtwork(item.id, onlineArt)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun setupTrackInfo() {
        val t = track ?: return
        binding.sheetTrackTitle.text = t.name
        val attribution = com.clean.files.data.online.providers.MusicProvider.getAttribution(t)
        binding.sheetTrackArtist.text = "$attribution ${t.artist ?: "Unknown Artist"}"
        binding.sheetAlbumArt.imageTintList = null
        binding.sheetAlbumArt.setPadding(0, 0, 0, 0)

        if (!t.albumArtUrl.isNullOrEmpty()) {
            binding.sheetAlbumArt.load(t.albumArtUrl) {
                crossfade(true)
                placeholder(R.drawable.ic_music)
                error(R.drawable.ic_music)
            }
        } else if (t.category == com.clean.files.data.model.FileCategory.VIDEO || t.name.endsWith(".mp4", ignoreCase = true)) {
            com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(binding.sheetAlbumArt, t, 300, 300)
        } else {
            binding.sheetAlbumArt.setImageResource(R.drawable.ic_music)
            resolveOnlineArtwork(t)
        }

        binding.btnSheetQueue.setOnClickListener {
            (activity as? com.clean.files.ui.MainActivity)?.openMusicQueueSheet()
        }

        binding.btnSheetViewAllQueue.setOnClickListener {
            (activity as? com.clean.files.ui.MainActivity)?.openMusicQueueSheet()
        }

        binding.btnSheetClose.setOnClickListener {
            dismiss()
        }

        updateFavoriteButton(t)
        updateShuffleButton()
        updateRepeatButton()
    }

    private fun updateQueueSection() {
        val b = _binding ?: return
        // Take a thread-safe snapshot of the queue to completely prevent ConcurrentModificationException
        val queueSnapshot = synchronized(MusicPlayerManager.musicQueue) {
            MusicPlayerManager.musicQueue.toList()
        }
        val currentIndex = MusicPlayerManager.currentQueueIndex

        val upcomingTracks = if (queueSnapshot.isNotEmpty() && currentIndex in 0 until queueSnapshot.size - 1) {
            queueSnapshot.subList(currentIndex + 1, queueSnapshot.size).toList()
        } else {
            emptyList()
        }

        b.tvSheetQueueSubtitle.text = if (upcomingTracks.isNotEmpty()) {
            "Playing from queue • ${upcomingTracks.size} upcoming"
        } else {
            "End of queue • Autoplaying similar vibes"
        }

        // If upcoming queue has no songs, trigger auto-vibe so upcoming songs show right away
        if (upcomingTracks.isEmpty()) {
            context?.let { ctx ->
                MusicPlayerManager.triggerAutoQueueIfNeeded(ctx)
            }
        }

        // 1. Spotlight: Immediate Next Song (Like Spotify)
        val nextSong = upcomingTracks.firstOrNull()
        if (nextSong != null) {
            b.cardSheetNextSpotlight.visibility = View.VISIBLE
            b.tvSheetNextTitle.text = nextSong.name
            b.tvSheetNextArtist.text = nextSong.artist ?: "Unknown Artist"
            b.ivSheetNextArt.imageTintList = null
            b.ivSheetNextArt.setPadding(0, 0, 0, 0)

            if (!nextSong.albumArtUrl.isNullOrEmpty()) {
                b.ivSheetNextArt.load(nextSong.albumArtUrl) {
                    crossfade(true)
                    placeholder(R.drawable.ic_music)
                    error(R.drawable.ic_music)
                }
            } else if (nextSong.category == com.clean.files.data.model.FileCategory.VIDEO || nextSong.name.endsWith(".mp4", ignoreCase = true)) {
                com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(b.ivSheetNextArt, nextSong, 100, 100)
            } else {
                b.ivSheetNextArt.setImageResource(R.drawable.ic_music)
            }

            val playNextListener = View.OnClickListener {
                context?.let { ctx ->
                    MusicPlayerManager.playTrack(ctx, nextSong)
                }
            }
            b.cardSheetNextSpotlight.setOnClickListener(playNextListener)
            b.btnSheetNextPlay.setOnClickListener(playNextListener)
        } else {
            b.cardSheetNextSpotlight.visibility = View.GONE
        }

        // 2. Upcoming tracks after the immediate next track
        val subsequentTracks = if (upcomingTracks.size > 1) {
            upcomingTracks.subList(1, upcomingTracks.size).toList()
        } else {
            emptyList()
        }

        if (subsequentTracks.isNotEmpty()) {
            b.recyclerSheetUpcomingQueue.visibility = View.VISIBLE
            queueAdapter?.setItems(subsequentTracks)
            b.tvSheetQueueEmpty.visibility = View.GONE
        } else {
            b.recyclerSheetUpcomingQueue.visibility = View.GONE
            queueAdapter?.setItems(emptyList())
            b.tvSheetQueueEmpty.visibility = if (nextSong == null) View.VISIBLE else View.GONE
        }
    }

    inner class SheetQueueAdapter(
        private var items: List<FileItem>,
        private val onItemClick: (FileItem) -> Unit
    ) : RecyclerView.Adapter<SheetQueueAdapter.ViewHolder>() {

        fun setItems(newItems: List<FileItem>) {
            this.items = newItems.toList()
            notifyDataSetChanged()
        }

        inner class ViewHolder(val itemBinding: ItemSheetQueueTrackBinding) :
            RecyclerView.ViewHolder(itemBinding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = ItemSheetQueueTrackBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items.getOrNull(position) ?: return
            val b = holder.itemBinding
            b.tvQueueItemTitle.text = item.name
            val dur = FileUtils.formatDuration(item.durationMs)
            val art = item.artist ?: "Unknown Artist"
            b.tvQueueItemArtistDuration.text = "$art • $dur"

            b.ivQueueItemArt.imageTintList = null
            b.ivQueueItemArt.setPadding(0, 0, 0, 0)
            if (!item.albumArtUrl.isNullOrEmpty()) {
                b.ivQueueItemArt.load(item.albumArtUrl) {
                    crossfade(true)
                    placeholder(R.drawable.ic_music)
                    error(R.drawable.ic_music)
                }
            } else if (item.category == com.clean.files.data.model.FileCategory.VIDEO || item.name.endsWith(".mp4", ignoreCase = true)) {
                com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(b.ivQueueItemArt, item, 80, 80)
            } else {
                b.ivQueueItemArt.setImageResource(R.drawable.ic_music)
            }

            val clickListener = View.OnClickListener { onItemClick(item) }
            b.root.setOnClickListener(clickListener)
            b.ivQueueItemPlay.setOnClickListener(clickListener)

            b.ivQueueItemRemove.setOnClickListener {
                context?.let { ctx ->
                    MusicPlayerManager.removeFromQueue(ctx, item.id)
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    private fun setupPlaybackControls() {
        val p = player ?: return

        updatePlayPauseButton(p.isPlaying)

        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _binding?.let { updatePlayPauseButton(isPlaying) }
            }
        })

        binding.sheetBtnPlayPause.setOnClickListener {
            if (p.isPlaying) p.pause() else p.play()
        }

        binding.sheetBtnPrev.setOnClickListener {
            (activity as? com.clean.files.ui.MainActivity)?.playPreviousTrack()
        }

        binding.sheetBtnNext.setOnClickListener {
            (activity as? com.clean.files.ui.MainActivity)?.playNextTrack()
        }

        binding.sheetBtnShuffle.setOnClickListener {
            MusicPlayerManager.toggleShuffle()
            updateShuffleButton()
        }

        binding.sheetBtnRepeat.setOnClickListener {
            MusicPlayerManager.toggleRepeatMode()
            updateRepeatButton()
        }

        binding.sheetBtnFavorite.setOnClickListener {
            val t = track ?: return@setOnClickListener
            val isNowFav = com.clean.files.core.player.PlaylistManager.toggleFavorite(requireContext(), t)
            updateFavoriteButton(t)
            android.widget.Toast.makeText(
                requireContext(),
                if (isNowFav) "Added to Favorites ❤️" else "Removed from Favorites",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }

        binding.sheetSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.sheetTvCurrentTime.text = FileUtils.formatDuration(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserTrackingSeek = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserTrackingSeek = false
                seekBar?.let { p.seekTo(it.progress.toLong()) }
            }
        })

        // Echo Music Start Radio
        binding.sheetBtnStartRadio.setOnClickListener {
            val t = track ?: MusicPlayerManager.currentPlayingTrack ?: return@setOnClickListener
            MusicPlayerManager.autoQueueSimilarVibe(requireContext(), t, forceRefresh = true)
            android.widget.Toast.makeText(requireContext(), "📻 Echo Music Radio started for ${t.name}", android.widget.Toast.LENGTH_SHORT).show()
        }

        // Echo Music Playback Speed
        binding.sheetBtnPlaybackSpeed.text = "⚡ ${MusicPlayerManager.currentPlaybackSpeed}x Speed"
        binding.sheetBtnPlaybackSpeed.setOnClickListener {
            val speeds = arrayOf("0.5x", "0.75x", "1.0x (Normal)", "1.25x", "1.5x", "1.75x", "2.0x")
            val speedValues = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("Playback Speed")
                .setItems(speeds) { _, which ->
                    val chosen = speedValues[which]
                    MusicPlayerManager.setPlaybackSpeed(chosen)
                    binding.sheetBtnPlaybackSpeed.text = "⚡ ${chosen}x Speed"
                }
                .show()
        }

        // Echo Music Sleep Timer
        if (MusicPlayerManager.isSleepTimerActive()) {
            val remainingSec = (MusicPlayerManager.sleepTimerEndTimestamp - System.currentTimeMillis()) / 1000
            val remMin = (remainingSec / 60).coerceAtLeast(1)
            binding.sheetBtnSleepTimer.text = "⏱ $remMin min left"
        } else {
            binding.sheetBtnSleepTimer.text = "⏱ Sleep Timer"
        }
        binding.sheetBtnSleepTimer.setOnClickListener {
            val options = arrayOf("15 minutes", "30 minutes", "45 minutes", "60 minutes", "❌ Turn Off Timer")
            val minutes = intArrayOf(15, 30, 45, 60, 0)
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("Sleep Timer")
                .setItems(options) { _, which ->
                    val m = minutes[which]
                    if (m > 0) {
                        MusicPlayerManager.startSleepTimer(m) {
                            _binding?.sheetBtnSleepTimer?.text = "⏱ Sleep Timer"
                        }
                        binding.sheetBtnSleepTimer.text = "⏱ $m min left"
                        android.widget.Toast.makeText(requireContext(), "Sleep timer set for $m minutes", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        MusicPlayerManager.cancelSleepTimer()
                        binding.sheetBtnSleepTimer.text = "⏱ Sleep Timer"
                        android.widget.Toast.makeText(requireContext(), "Sleep timer canceled", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }

        // Echo Music Track Info
        binding.sheetBtnSongInfo.setOnClickListener {
            val t = track ?: MusicPlayerManager.currentPlayingTrack ?: return@setOnClickListener
            com.clean.files.ui.music.SongOptionsHelper.showTrackInfoDialog(requireContext(), t)
        }
    }

    private fun updateFavoriteButton(item: FileItem?) {
        val b = _binding ?: return
        val t = item ?: return
        val isFav = com.clean.files.core.player.PlaylistManager.isFavorite(requireContext(), t.id)
        if (isFav) {
            b.sheetBtnFavorite.setImageResource(R.drawable.ic_favorite)
            b.sheetBtnFavorite.imageTintList = null
        } else {
            b.sheetBtnFavorite.setImageResource(R.drawable.ic_favorite_border)
            b.sheetBtnFavorite.imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.text_light)
        }
    }

    private fun updateShuffleButton() {
        val b = _binding ?: return
        val enabled = MusicPlayerManager.isShuffleEnabled
        b.sheetBtnShuffle.imageTintList = ContextCompat.getColorStateList(
            requireContext(),
            if (enabled) R.color.liquid_cyan else R.color.text_muted_light
        )
    }

    private fun updateRepeatButton() {
        val b = _binding ?: return
        when (MusicPlayerManager.repeatMode) {
            com.clean.files.core.player.RepeatMode.OFF -> {
                b.sheetBtnRepeat.setImageResource(R.drawable.ic_repeat)
                b.sheetBtnRepeat.imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.text_muted_light)
            }
            com.clean.files.core.player.RepeatMode.ALL -> {
                b.sheetBtnRepeat.setImageResource(R.drawable.ic_repeat)
                b.sheetBtnRepeat.imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.liquid_cyan)
            }
            com.clean.files.core.player.RepeatMode.ONE -> {
                b.sheetBtnRepeat.setImageResource(R.drawable.ic_repeat_one)
                b.sheetBtnRepeat.imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.liquid_cyan)
            }
        }
    }

    private fun updatePlayPauseButton(isPlaying: Boolean) {
        binding.sheetBtnPlayPause.setImageResource(
            if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
    }

    private var volumeReceiver: BroadcastReceiver? = null

    /**
     * 300% Sound Booster setup synced seamlessly with mobile hardware volume.
     */
    private fun setupVolumeBooster() {
        val audioManager = requireContext().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxSys = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curSys = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val sysPercent = (curSys * 100) / maxSys
        val currentVol = if (AudioEffectsManager.volumePercent > 100) AudioEffectsManager.volumePercent else sysPercent

        binding.sheetSeekVolume.progress = currentVol
        updateVolumeBadge(currentVol)

        binding.sheetSeekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    AudioEffectsManager.applyVolume(audioManager, progress)
                    updateVolumeBadge(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Listen for mobile phone hardware volume button events
        try {
            volumeReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (isAdded && _binding != null) {
                        val am = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val pct = (cur * 100) / max
                        if (AudioEffectsManager.volumePercent <= 100) {
                            binding.sheetSeekVolume.progress = pct
                            updateVolumeBadge(pct)
                        }
                    }
                }
            }
            val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            requireContext().registerReceiver(volumeReceiver, filter)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Quick volume chips
        binding.chipVol100.setOnClickListener {
            setQuickVolume(audioManager, 100)
        }
        binding.chipVol150.setOnClickListener {
            setQuickVolume(audioManager, 150)
        }
        binding.chipVol200.setOnClickListener {
            setQuickVolume(audioManager, 200)
        }
        binding.chipVol300.setOnClickListener {
            setQuickVolume(audioManager, 300)
        }
    }

    private fun setQuickVolume(audioManager: AudioManager, target: Int) {
        binding.sheetSeekVolume.progress = target
        AudioEffectsManager.applyVolume(audioManager, target)
        updateVolumeBadge(target)
    }

    private fun updateVolumeBadge(vol: Int) {
        if (vol > 100) {
            binding.sheetTvVolumeBadge.text = "$vol% 🔥 SUPER BOOST"
            binding.sheetTvVolumeBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.liquid_purple))
        } else {
            binding.sheetTvVolumeBadge.text = "$vol%"
            binding.sheetTvVolumeBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.liquid_cyan))
        }
    }

    /**
     * Treble & Vocal Clarity setup.
     */
    private fun setupTrebleBoost() {
        val currentTreble = AudioEffectsManager.treblePercent
        binding.sheetSeekTreble.progress = currentTreble
        updateTrebleBadge(currentTreble)

        binding.sheetSeekTreble.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    AudioEffectsManager.applyTreble(progress)
                    updateTrebleBadge(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateTrebleBadge(progress: Int) {
        binding.sheetTvTrebleBadge.text = when (progress) {
            0 -> "0% (Very Low)"
            100 -> "100% (High)"
            else -> "$progress%"
        }
    }

    /**
     * Bass Boost setup.
     */
    private fun setupBassBoost() {
        val currentBass = AudioEffectsManager.bassPercent
        binding.sheetSeekBass.progress = currentBass
        updateBassBadge(currentBass)

        binding.sheetSeekBass.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    AudioEffectsManager.applyBass(progress)
                    updateBassBadge(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateBassBadge(progress: Int) {
        binding.sheetTvBassBadge.text = when (progress) {
            0 -> "0% (Very Low)"
            100 -> "100% (High)"
            else -> "$progress%"
        }
    }

    /**
     * Dolby 3D Spatial Virtualizer setup.
     */
    private fun setupDolbyVirtualizer() {
        val currentDolby = AudioEffectsManager.dolbyPercent
        binding.sheetSeekDolby.progress = currentDolby
        binding.sheetTvDolbyBadge.text = "$currentDolby%"

        binding.sheetSeekDolby.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    AudioEffectsManager.applyDolby(progress)
                    binding.sheetTvDolbyBadge.text = "$progress%"
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    /**
     * Equalizer Presets setup.
     */
    private fun setupEqualizerPresets() {
        val presets = listOf(
            binding.presetFlat to "Normal",
            binding.presetBass to "Bass Boost",
            binding.presetRock to "Rock",
            binding.presetPop to "Pop",
            binding.presetVocal to "Vocal",
            binding.presetDolby to "Dolby 3D"
        )

        updatePresetUI(presets, AudioEffectsManager.currentPreset)

        for ((view, name) in presets) {
            view.setOnClickListener {
                AudioEffectsManager.applyPreset(name)
                updatePresetUI(presets, name)
            }
        }
    }

    private fun updatePresetUI(presets: List<Pair<TextView, String>>, activePreset: String) {
        val activeBg = ContextCompat.getDrawable(requireContext(), R.drawable.bg_liquid_chip)
        val selectedColor = ContextCompat.getColor(requireContext(), R.color.white)
        val unselectedColor = ContextCompat.getColor(requireContext(), R.color.text_muted_light)

        for ((view, name) in presets) {
            if (name == activePreset) {
                view.setTextColor(selectedColor)
                view.alpha = 1.0f
            } else {
                view.setTextColor(unselectedColor)
                view.alpha = 0.6f
            }
        }
    }

    override fun onDestroyView() {
        try {
            volumeReceiver?.let { requireContext().unregisterReceiver(it) }
        } catch (e: Exception) {}
        volumeReceiver = null
        com.clean.files.core.player.MusicPlayerManager.removeListener(playbackListener)
        progressHandler.removeCallbacks(progressRunnable)
        queueAdapter = null
        super.onDestroyView()
        _binding = null
    }
}
