package com.clean.files.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import coil.load
import com.clean.files.R
import com.clean.files.core.audio.AudioEffectsManager
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.databinding.ActivityMainBinding
import com.clean.files.service.AudioPlaybackService
import com.clean.files.ui.music.MusicFragment
import com.clean.files.ui.photos.PhotosFragment
import com.clean.files.ui.player.MusicPlayerBottomSheet
import com.clean.files.ui.player.MusicQueueBottomSheet
import com.clean.files.ui.recents.RecentsFragment
import com.clean.files.ui.videos.VideosFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var activeMusicSheet: MusicPlayerBottomSheet? = null

    private val playbackListener = object : MusicPlayerManager.PlaybackListener {
        override fun onTrackChanged(track: FileItem?) {
            updateMiniPlayerUI(track)
            activeMusicSheet?.refreshTrackInfo(track)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            binding.miniPlayerBar.miniPlayerBtnPlayPause.setImageResource(
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            )
            updateMiniPlayerVisibility()
        }

        override fun onQueueChanged(queue: List<FileItem>, currentIndex: Int) {
            // Queue sync handled directly by MusicPlayerManager
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val hasVisualAccess = (permissions[Manifest.permission.READ_MEDIA_IMAGES] == true) ||
                (Build.VERSION.SDK_INT >= 34 && permissions[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true)
        val hasAudio = permissions[Manifest.permission.READ_MEDIA_AUDIO] == true
        val hasLegacyStorage = permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true

        if (hasVisualAccess || hasAudio || hasLegacyStorage || permissions.values.any { it }) {
            binding.viewPager.adapter?.notifyDataSetChanged()
        } else {
            Toast.makeText(this, "Storage permission is needed to browse files", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)

            WindowCompat.setDecorFitsSystemWindows(window, false)

            ViewCompat.setOnApplyWindowInsetsListener(binding.mainCoordinator) { _, windowInsets ->
                val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
                binding.mainCoordinator.setPadding(systemBars.left, systemBars.top, systemBars.right, 0)
                binding.bottomContainer.setPadding(0, 0, 0, systemBars.bottom)

                val navHeightPx = (56 * resources.displayMetrics.density).toInt()
                val params = binding.viewPager.layoutParams as? ViewGroup.MarginLayoutParams
                params?.let {
                    it.bottomMargin = navHeightPx + systemBars.bottom
                    binding.viewPager.layoutParams = it
                }

                windowInsets
            }

            enableHighRefreshRate()
            setupViewPager()
            setupBottomNavigation()
            setupMiniPlayerControls()
            setupBackNavigation()
            AudioEffectsManager.init(this)

            MusicPlayerManager.addListener(playbackListener)
            handlePlayIntent(intent)
            if (intent.getStringExtra("EXTRA_PLAY_TRACK_URI") == null) {
                MusicPlayerManager.restoreState(this)
            }

            checkDirectMusicOpen(intent)
            checkAndRequestPermissions()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun enableHighRefreshRate() {
        try {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            )
        } catch (e: Exception) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.post {
                try {
                    val currentDisplay = display
                    val supportedModes = currentDisplay?.supportedModes
                    val maxMode = supportedModes?.maxByOrNull { it.refreshRate }
                    if (maxMode != null && maxMode.refreshRate >= 90f) {
                        window.attributes = window.attributes.apply {
                            preferredDisplayModeId = maxMode.modeId
                            preferredRefreshRate = maxMode.refreshRate
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (intent.getBooleanExtra("EXTRA_OPEN_NOW_PLAYING", false)) {
            intent.removeExtra("EXTRA_OPEN_NOW_PLAYING")
            checkDirectMusicOpen(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePlayIntent(intent)
        checkDirectMusicOpen(intent)
    }

    private fun checkDirectMusicOpen(intent: Intent?) {
        val shouldOpen = MusicPlayerManager.isPlaying() ||
                intent?.getBooleanExtra("EXTRA_OPEN_NOW_PLAYING", false) == true

        if (shouldOpen) {
            binding.root.post {
                binding.viewPager.setCurrentItem(3, false)
                binding.bottomNav.selectedItemId = R.id.nav_music
                openMusicBoosterSheet()
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            private var lastBackPressTime = 0L

            override fun handleOnBackPressed() {
                // If on Photos (1), Videos (2), or Music (3), return to Recents (0) instead of closing the app!
                if (binding.viewPager.currentItem != 0) {
                    binding.viewPager.setCurrentItem(0, true)
                    return
                }

                val now = System.currentTimeMillis()
                if (now - lastBackPressTime < 2000) {
                    finish()
                } else {
                    lastBackPressTime = now
                    Toast.makeText(this@MainActivity, "Press back again to exit", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun setupViewPager() {
        binding.viewPager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = 4

            override fun createFragment(position: Int): Fragment {
                return when (position) {
                    0 -> RecentsFragment()
                    1 -> PhotosFragment()
                    2 -> VideosFragment()
                    else -> MusicFragment()
                }
            }
        }

        binding.viewPager.isUserInputEnabled = true
        binding.viewPager.offscreenPageLimit = 1

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val menuId = when (position) {
                    0 -> R.id.nav_recents
                    1 -> R.id.nav_photos
                    2 -> R.id.nav_videos
                    else -> R.id.nav_music
                }
                binding.bottomNav.selectedItemId = menuId
                updateMiniPlayerVisibility()
            }
        })
    }

    private fun setupBottomNavigation() {
        binding.bottomNav.isItemActiveIndicatorEnabled = false
        binding.bottomNav.setOnItemSelectedListener { item ->
            val page = when (item.itemId) {
                R.id.nav_recents -> 0
                R.id.nav_photos -> 1
                R.id.nav_videos -> 2
                R.id.nav_music -> 3
                else -> 0
            }
            binding.viewPager.setCurrentItem(page, true)
            true
        }
    }

    private fun setupMiniPlayerControls() {
        binding.miniPlayerBar.miniPlayerBtnPlayPause.setOnClickListener {
            MusicPlayerManager.togglePlayPause(this)
        }

        binding.miniPlayerBar.miniPlayerBtnNext.setOnClickListener {
            MusicPlayerManager.playNextTrack(this)
        }

        binding.miniPlayerBar.miniPlayerBtnEffects.setOnClickListener {
            openMusicBoosterSheet()
        }

        binding.miniPlayerBar.miniPlayerTitle.setOnClickListener {
            openMusicBoosterSheet()
        }

        binding.miniPlayerBar.miniPlayerArtist.setOnClickListener {
            openMusicBoosterSheet()
        }

        binding.miniPlayerBar.miniPlayerAlbumArt.setOnClickListener {
            openMusicBoosterSheet()
        }

        binding.miniPlayerBar.miniPlayerBtnClose.setOnClickListener {
            val player = MusicPlayerManager.getPlayer(this)
            player.pause()
            binding.miniPlayerBar.root.visibility = View.GONE
        }
    }

    fun updateMiniPlayerVisibility() {
        val track = MusicPlayerManager.currentPlayingTrack
        val currentTab = binding.viewPager.currentItem
        // Tab 0 is Recents
        val isRecents = (currentTab == 0)
        val isOnlineTrack = track != null && !MusicPlayerManager.isOfflineTrack(track)

        // Mini player only shows when playing online music AND NOT on Recents
        val shouldShow = !isRecents && isOnlineTrack && track != null
        binding.miniPlayerBar.root.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun updateMiniPlayerUI(track: FileItem?) {
        if (track == null) {
            binding.miniPlayerBar.root.visibility = View.GONE
            return
        }

        updateMiniPlayerVisibility()
        binding.miniPlayerBar.miniPlayerTitle.text = track.name
        binding.miniPlayerBar.miniPlayerArtist.text = track.artist ?: "Unknown Artist"

        val isVideoMp4 = track.category == FileCategory.VIDEO ||
                track.name.endsWith(".mp4", ignoreCase = true)

        if (!track.albumArtUrl.isNullOrEmpty()) {
            binding.miniPlayerBar.miniPlayerAlbumArt.load(track.albumArtUrl) {
                crossfade(true)
                placeholder(R.drawable.ic_music)
                error(R.drawable.ic_music)
            }
        } else if (isVideoMp4) {
            com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(
                binding.miniPlayerBar.miniPlayerAlbumArt,
                track,
                100,
                100
            )
        } else {
            binding.miniPlayerBar.miniPlayerAlbumArt.setImageResource(R.drawable.ic_music)
        }

        binding.miniPlayerBar.miniPlayerBtnPlayPause.setImageResource(
            if (MusicPlayerManager.isPlaying()) R.drawable.ic_pause else R.drawable.ic_play
        )
    }

    fun openMusicBoosterSheet() {
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return
        if (activeMusicSheet?.dialog?.isShowing == true) return
        val existing = supportFragmentManager.findFragmentByTag("MusicPlayerBottomSheet") as? MusicPlayerBottomSheet
        if (existing?.dialog?.isShowing == true) return

        try {
            val sheet = MusicPlayerBottomSheet.newInstance()
            activeMusicSheet = sheet
            val player = MusicPlayerManager.getPlayer(this)
            val track = MusicPlayerManager.currentPlayingTrack
            sheet.attachPlayerAndTrack(player, track)
            sheet.show(supportFragmentManager, "MusicPlayerBottomSheet")
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun openMusicQueueSheet() {
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return
        try {
            val sheet = MusicQueueBottomSheet.newInstance(
                queue = MusicPlayerManager.musicQueue,
                onTrackSelected = { selected ->
                    MusicPlayerManager.playTrack(this, selected)
                },
                onQueueModified = { modified ->
                    MusicPlayerManager.updateQueue(modified)
                }
            )
            sheet.show(supportFragmentManager, "MusicQueueBottomSheet")
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun playTrackWithVibeQueue(track: FileItem) {
        if (!androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
        MusicPlayerManager.playTrackWithVibeQueue(this, track)
    }

    fun playTrack(track: FileItem, queue: List<FileItem>? = null) {
        if (!androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
        MusicPlayerManager.playTrack(this, track, queue)
    }

    fun playNextTrack() {
        MusicPlayerManager.playNextTrack(this)
    }

    fun playPreviousTrack() {
        MusicPlayerManager.playPreviousTrack(this)
    }

    fun addToQueue(track: FileItem) {
        MusicPlayerManager.addToQueue(this, track)
    }

    fun playNext(track: FileItem) {
        MusicPlayerManager.playNext(this, track)
    }

    private fun handlePlayIntent(intent: Intent?) {
        val uriStr = intent?.getStringExtra("EXTRA_PLAY_TRACK_URI") ?: intent?.dataString ?: return
        val name = intent?.getStringExtra("EXTRA_PLAY_TRACK_NAME") ?: uriStr.substringAfterLast('/')
        val artist = intent?.getStringExtra("EXTRA_PLAY_TRACK_ARTIST")
        val path = intent?.getStringExtra("EXTRA_PLAY_TRACK_PATH") ?: uriStr

        val item = FileItem(
            id = uriStr.hashCode().toLong(),
            name = name,
            path = path,
            uri = Uri.parse(uriStr),
            size = 0,
            dateModified = System.currentTimeMillis() / 1000,
            mimeType = "audio/*",
            category = FileCategory.AUDIO,
            artist = artist
        )
        playTrack(item)
    }

    private fun checkAndRequestPermissions() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (!Environment.isExternalStorageManager()) {
                    try {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                            data = Uri.parse("package:$packageName")
                        }
                        startActivity(intent)
                    } catch (e: Exception) {
                        val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        startActivity(intent)
                    }
                }
            }

            val requiredPermissions = mutableListOf<String>()

            if (Build.VERSION.SDK_INT >= 34) {
                requiredPermissions.add(Manifest.permission.READ_MEDIA_IMAGES)
                requiredPermissions.add(Manifest.permission.READ_MEDIA_VIDEO)
                requiredPermissions.add(Manifest.permission.READ_MEDIA_AUDIO)
                requiredPermissions.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                requiredPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requiredPermissions.add(Manifest.permission.READ_MEDIA_IMAGES)
                requiredPermissions.add(Manifest.permission.READ_MEDIA_VIDEO)
                requiredPermissions.add(Manifest.permission.READ_MEDIA_AUDIO)
                requiredPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                requiredPermissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
                requiredPermissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }

            val missing = requiredPermissions.filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }

            val filteredMissing = if (Build.VERSION.SDK_INT >= 34) {
                val hasVisual = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
                if (hasVisual) {
                    missing.filter { it != Manifest.permission.READ_MEDIA_IMAGES && it != Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED }
                } else {
                    missing
                }
            } else {
                missing
            }

            if (filteredMissing.isNotEmpty()) {
                permissionLauncher.launch(filteredMissing.toTypedArray())
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onDestroy() {
        MusicPlayerManager.removeListener(playbackListener)
        // If music was stopped/paused, stop foreground playback service
        if (!MusicPlayerManager.isPlaying()) {
            try {
                val stopIntent = Intent(this, AudioPlaybackService::class.java).apply {
                    action = AudioPlaybackService.ACTION_STOP
                }
                startService(stopIntent)
            } catch (e: Exception) {}
        }
        super.onDestroy()
    }
}
