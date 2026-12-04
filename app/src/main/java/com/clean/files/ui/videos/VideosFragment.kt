package com.clean.files.ui.videos

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.clean.files.R
import com.clean.files.core.utils.DragSelectTouchListener
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.MediaFolder
import com.clean.files.data.model.VideoTimelineItem
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.FragmentVideosBinding
import com.clean.files.ui.common.FolderActionBottomSheet
import com.clean.files.ui.common.MediaFolderAdapter
import com.clean.files.ui.media.FolderMediaActivity
import com.clean.files.ui.recents.RecentsAdapter
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VideosFragment : Fragment() {

    private var _binding: FragmentVideosBinding? = null
    private val binding get() = _binding!!

    private lateinit var repository: FileRepository
    private lateinit var folderAdapter: MediaFolderAdapter
    private lateinit var videosAdapter: VideosAdapter
    private lateinit var dragSelectTouchListener: DragSelectTouchListener
    private var backCallback: OnBackPressedCallback? = null

    private var isFolderMode = true
    private var isCompactGrid = true

    private var rawFolders = listOf<MediaFolder>()
    private var rawVideos = listOf<FileItem>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVideosBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = FileRepository(requireContext())

        setupAdapters()
        setupListeners()
        setupSelectionListeners()
        setupBackHandler()
        loadVideosData()
    }

    private fun setupAdapters() {
        folderAdapter = MediaFolderAdapter(
            onFolderClick = { folder ->
                val intent = Intent(requireContext(), FolderMediaActivity::class.java).apply {
                    putExtra(FolderMediaActivity.EXTRA_FOLDER_PATH, folder.path)
                    putExtra(FolderMediaActivity.EXTRA_FOLDER_NAME, folder.name)
                    putExtra(FolderMediaActivity.EXTRA_IS_VIDEO, true)
                }
                startActivity(intent)
            },
            onFolderLongClick = { folder ->
                showFolderActions(folder)
            }
        )

        videosAdapter = VideosAdapter(
            onVideoClick = { videoItem ->
                com.clean.files.core.utils.MediaViewerManager.videoList = rawVideos
                com.clean.files.core.utils.MediaViewerManager.currentVideoIndex = rawVideos.indexOfFirst { it.id == videoItem.id }.coerceAtLeast(0)
                FileUtils.openFile(requireContext(), videoItem)
            },
            onVideoAction = { videoItem, action ->
                handleVideoAction(videoItem, action)
            },
            onVideoLongClick = { _, position ->
                updateSelectionUI(videosAdapter.selectedItemIds.size)
                dragSelectTouchListener.startDragSelection(position)
            },
            onSelectionCountChanged = { count ->
                updateSelectionUI(count)
            }
        )

        dragSelectTouchListener = DragSelectTouchListener(
            onSelectRange = { from, to, selected ->
                videosAdapter.selectRange(from, to, selected)
            }
        )
        dragSelectTouchListener.attachToRecyclerView(binding.recyclerVideos)
        binding.recyclerVideos.setHasFixedSize(true)
        binding.recyclerVideos.setItemViewCacheSize(30)
        (binding.recyclerVideos.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false

        updateLayout()
    }

    private fun showFolderActions(folder: MediaFolder) {
        val sheet = FolderActionBottomSheet.newInstance(folder.path, folder.name) {
            loadVideosData()
        }
        sheet.show(childFragmentManager, "FolderActionBottomSheet")
    }

    private fun setupBackHandler() {
        backCallback?.remove()
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (videosAdapter.isSelectionMode) {
                    videosAdapter.exitSelectionMode()
                    updateSelectionUI(0)
                }
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback!!)
    }

    private fun setupSelectionListeners() {
        binding.btnSelectionClose.setOnClickListener {
            videosAdapter.exitSelectionMode()
            updateSelectionUI(0)
        }

        binding.btnSelectionSelectAll.setOnClickListener {
            if (videosAdapter.selectedItemIds.size == rawVideos.size) {
                videosAdapter.exitSelectionMode()
                updateSelectionUI(0)
            } else {
                videosAdapter.selectAll(rawVideos)
                updateSelectionUI(rawVideos.size)
            }
        }

        binding.btnSelectionShare.setOnClickListener {
            shareSelectedVideos()
        }

        binding.btnSelectionDelete.setOnClickListener {
            deleteSelectedVideos()
        }
    }

    private fun updateSelectionUI(count: Int) {
        val b = _binding ?: return
        if (count > 0 && videosAdapter.isSelectionMode) {
            b.layoutSelectionHeader.visibility = View.VISIBLE
            b.tvSelectionCount.text = "$count selected"
            backCallback?.isEnabled = true
        } else {
            b.layoutSelectionHeader.visibility = View.GONE
            backCallback?.isEnabled = false
        }
    }

    private fun shareSelectedVideos() {
        val selectedFiles = videosAdapter.getSelectedFiles(rawVideos)
        if (selectedFiles.isEmpty()) return

        if (selectedFiles.size == 1) {
            FileUtils.shareFile(requireContext(), selectedFiles.first())
            return
        }

        val uris = ArrayList<Uri>()
        for (f in selectedFiles) {
            uris.add(f.uri)
        }

        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "video/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share ${selectedFiles.size} Videos"))
    }

    private fun deleteSelectedVideos() {
        val selectedFiles = videosAdapter.getSelectedFiles(rawVideos)
        if (selectedFiles.isEmpty()) return

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_delete)
            .setMessage("Delete ${selectedFiles.size} selected videos permanently?")
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    var deletedCount = 0
                    for (file in selectedFiles) {
                        if (repository.deleteFile(file)) {
                            deletedCount++
                        }
                    }
                    videosAdapter.exitSelectionMode()
                    updateSelectionUI(0)
                    Toast.makeText(requireContext(), "Deleted $deletedCount videos", Toast.LENGTH_SHORT).show()
                    loadVideosData()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun setupListeners() {
        binding.swipeRefreshVideos.setOnRefreshListener {
            loadVideosData()
        }

        binding.btnTabVideoFolders.setOnClickListener {
            if (!isFolderMode) {
                isFolderMode = true
                binding.btnTabVideoFolders.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                binding.btnTabAllVideos.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                updateLayout()
            }
        }

        binding.btnTabAllVideos.setOnClickListener {
            if (isFolderMode) {
                isFolderMode = false
                binding.btnTabAllVideos.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                binding.btnTabVideoFolders.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                updateLayout()
            }
        }

        binding.btnVideoViewMode.setOnClickListener {
            isCompactGrid = !isCompactGrid
            videosAdapter.isCompactGrid = isCompactGrid
            folderAdapter.isGrid = isCompactGrid
            updateLayout()
            Toast.makeText(requireContext(), if (isCompactGrid) "Compact Grid" else "Detailed List", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateLayout() {
        val b = _binding ?: return
        if (isFolderMode) {
            if (isCompactGrid) {
                b.recyclerVideos.layoutManager = GridLayoutManager(requireContext(), 2)
            } else {
                b.recyclerVideos.layoutManager = LinearLayoutManager(requireContext())
            }
            b.recyclerVideos.adapter = folderAdapter
            folderAdapter.submitList(rawFolders)
            b.tvEmptyVideos.visibility = if (rawFolders.isEmpty()) View.VISIBLE else View.GONE
        } else {
            val gridLayoutManager = GridLayoutManager(requireContext(), if (isCompactGrid) 3 else 1).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        return if (videosAdapter.getItemViewType(position) == VideosAdapter.VIEW_TYPE_HEADER) {
                            if (isCompactGrid) 3 else 1
                        } else {
                            1
                        }
                    }
                }
            }
            b.recyclerVideos.layoutManager = gridLayoutManager
            videosAdapter.isCompactGrid = isCompactGrid
            b.recyclerVideos.adapter = videosAdapter

            val timelineItems = buildVideoTimeline(rawVideos)
            videosAdapter.submitList(timelineItems)
            b.tvEmptyVideos.visibility = if (rawVideos.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun buildVideoTimeline(videos: List<FileItem>): List<VideoTimelineItem> {
        val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        val grouped = videos.groupBy { it.dateModified / 86400L }
        val items = ArrayList<VideoTimelineItem>(videos.size + grouped.size)

        for ((_, videosInDay) in grouped) {
            val firstTime = videosInDay.first().dateModified * 1000
            val dateTitle = when {
                DateUtils.isToday(firstTime) -> "Today"
                DateUtils.isToday(firstTime + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
                else -> dateFormat.format(Date(firstTime))
            }
            items.add(VideoTimelineItem.DateHeader(dateTitle, videosInDay.size, videosInDay.map { it.id }))
            for (v in videosInDay) {
                items.add(VideoTimelineItem.Video(v))
            }
        }
        return items
    }

    fun loadVideosData() {
        val b = _binding ?: return
        b.swipeRefreshVideos.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                rawFolders = repository.getVideoFolders()
                rawVideos = repository.getVideos()

                if (_binding != null) {
                    updateLayout()
                    b.swipeRefreshVideos.isRefreshing = false
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _binding?.swipeRefreshVideos?.isRefreshing = false
            }
        }
    }

    fun loadVideos() {
        loadVideosData()
    }

    private fun handleVideoAction(item: FileItem, action: RecentsAdapter.ActionType) {
        when (action) {
            RecentsAdapter.ActionType.OPEN -> FileUtils.openFile(requireContext(), item)
            RecentsAdapter.ActionType.OPEN_WITH -> FileUtils.openWith(requireContext(), item)
            RecentsAdapter.ActionType.SHARE -> FileUtils.shareFile(requireContext(), item)
            RecentsAdapter.ActionType.CUT -> {
                com.clean.files.core.utils.FileClipboard.setClipboard(listOf(item), com.clean.files.core.utils.FileClipboard.Mode.CUT)
                Toast.makeText(requireContext(), "Cut: ${item.name}", Toast.LENGTH_SHORT).show()
            }
            RecentsAdapter.ActionType.COPY -> {
                com.clean.files.core.utils.FileClipboard.setClipboard(listOf(item), com.clean.files.core.utils.FileClipboard.Mode.COPY)
                Toast.makeText(requireContext(), "Copied: ${item.name}", Toast.LENGTH_SHORT).show()
            }
            RecentsAdapter.ActionType.COMPRESS -> {
                val file = java.io.File(item.path)
                val defaultZipName = "${item.name.substringBeforeLast('.')}.zip"
                val input = EditText(requireContext()).apply { setText(defaultZipName) }
                AlertDialog.Builder(requireContext())
                    .setTitle("Compress to ZIP")
                    .setView(input)
                    .setPositiveButton("Compress") { _, _ ->
                        val zipName = input.text.toString().trim().ifEmpty { defaultZipName }
                        val targetZip = java.io.File(file.parentFile ?: requireContext().filesDir, if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip")
                        viewLifecycleOwner.lifecycleScope.launch {
                            Toast.makeText(requireContext(), "Compressing...", Toast.LENGTH_SHORT).show()
                            val success = repository.compressFiles(listOf(item), targetZip)
                            if (success) {
                                Toast.makeText(requireContext(), "Compressed to ${targetZip.name}", Toast.LENGTH_SHORT).show()
                                loadVideosData()
                            } else {
                                Toast.makeText(requireContext(), "Compression failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            RecentsAdapter.ActionType.EXTRACT -> {
                val file = java.io.File(item.path)
                val destDir = java.io.File(file.parentFile ?: requireContext().filesDir, item.name.substringBeforeLast('.'))
                viewLifecycleOwner.lifecycleScope.launch {
                    Toast.makeText(requireContext(), "Extracting...", Toast.LENGTH_SHORT).show()
                    val success = repository.extractArchive(item, destDir)
                    if (success) {
                        Toast.makeText(requireContext(), "Extracted to ${destDir.name}", Toast.LENGTH_SHORT).show()
                        loadVideosData()
                    } else {
                        Toast.makeText(requireContext(), "Extraction failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            RecentsAdapter.ActionType.SET_AS_RINGTONE -> {
                com.clean.files.core.utils.RingtoneHelper.showSetAsRingtoneDialog(requireContext(), item)
            }
            RecentsAdapter.ActionType.RENAME -> {
                val input = EditText(requireContext()).apply { setText(item.name) }
                AlertDialog.Builder(requireContext())
                    .setTitle(R.string.action_rename)
                    .setView(input)
                    .setPositiveButton(R.string.save) { _, _ ->
                        val newName = input.text.toString().trim()
                        if (newName.isNotEmpty() && newName != item.name) {
                            viewLifecycleOwner.lifecycleScope.launch {
                                if (repository.renameFile(item, newName)) {
                                    Toast.makeText(requireContext(), "Renamed", Toast.LENGTH_SHORT).show()
                                    loadVideosData()
                                }
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            RecentsAdapter.ActionType.DELETE -> {
                AlertDialog.Builder(requireContext())
                    .setTitle(R.string.action_delete)
                    .setMessage(R.string.delete_confirm_msg)
                    .setPositiveButton(R.string.action_delete) { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            if (repository.deleteFile(item)) {
                                Toast.makeText(requireContext(), "Deleted", Toast.LENGTH_SHORT).show()
                                loadVideosData()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            RecentsAdapter.ActionType.DETAILS -> {
                val details = """
                    Name: ${item.name}
                    Duration: ${FileUtils.formatDuration(item.durationMs)}
                    Size: ${FileUtils.formatBytes(item.size)}
                    Path: ${item.path}
                """.trimIndent()
                AlertDialog.Builder(requireContext())
                    .setTitle(R.string.action_details)
                    .setMessage(details)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
