package com.clean.files.ui.media

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.ActivityFolderMediaBinding
import com.clean.files.ui.common.FileListAdapter
import com.clean.files.ui.recents.RecentsAdapter
import com.clean.files.ui.videos.VideosAdapter
import kotlinx.coroutines.launch

class FolderMediaActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FOLDER_PATH = "EXTRA_FOLDER_PATH"
        const val EXTRA_FOLDER_NAME = "EXTRA_FOLDER_NAME"
        const val EXTRA_IS_VIDEO = "EXTRA_IS_VIDEO"
    }

    private lateinit var binding: ActivityFolderMediaBinding
    private lateinit var repository: FileRepository

    private var folderPath: String = ""
    private var folderName: String = ""
    private var isVideo: Boolean = false
    private var isGridView: Boolean = true

    private var rawFiles = listOf<FileItem>()
    private var currentSort = SortOption.DATE_DESC

    private var videoAdapter: VideosAdapter? = null
    private var listAdapter: FileListAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFolderMediaBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = FileRepository(this)
        folderPath = intent.getStringExtra(EXTRA_FOLDER_PATH) ?: ""
        folderName = intent.getStringExtra(EXTRA_FOLDER_NAME) ?: "Media"
        isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)

        binding.toolbarFolderMedia.title = folderName
        binding.toolbarFolderMedia.setNavigationOnClickListener { finish() }

        setupViewModeToggle()
        setupSortChips()
        setupAdapters()
        loadFolderMedia()
    }

    private fun setupAdapters() {
        if (isVideo) {
            val dragSelectListener = com.clean.files.core.utils.DragSelectTouchListener(
                onSelectRange = { from, to, selected ->
                    videoAdapter?.selectRange(from, to, selected)
                }
            )
            dragSelectListener.attachToRecyclerView(binding.recyclerFolderMedia)

            videoAdapter = VideosAdapter(
                onVideoClick = { FileUtils.openFile(this, it) },
                onVideoAction = { item, action -> handleAction(item, action) },
                onVideoLongClick = { _, pos ->
                    dragSelectListener.startDragSelection(pos)
                }
            )
            updateLayoutManager()
            binding.recyclerFolderMedia.adapter = videoAdapter
        } else {
            listAdapter = FileListAdapter(
                onFileClick = { FileUtils.openFile(this, it) },
                onFileAction = { item, action -> handleAction(item, action) }
            )
            binding.recyclerFolderMedia.layoutManager = LinearLayoutManager(this)
            binding.recyclerFolderMedia.adapter = listAdapter
        }
    }

    private fun updateLayoutManager() {
        if (isVideo) {
            if (isGridView) {
                binding.recyclerFolderMedia.layoutManager = GridLayoutManager(this, 3)
                videoAdapter?.isCompactGrid = true
            } else {
                binding.recyclerFolderMedia.layoutManager = LinearLayoutManager(this)
                videoAdapter?.isCompactGrid = false
            }
        }
    }

    private fun setupViewModeToggle() {
        binding.btnFolderViewMode.setOnClickListener {
            isGridView = !isGridView
            updateLayoutManager()
            Toast.makeText(this, if (isGridView) "Compact Grid" else "Detailed List", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupSortChips() {
        binding.chipFolderSortDate.setOnClickListener {
            currentSort = if (currentSort == SortOption.DATE_DESC) SortOption.DATE_ASC else SortOption.DATE_DESC
            binding.chipFolderSortDate.text = if (currentSort == SortOption.DATE_DESC) "Date ↓" else "Date ↑"
            applySort()
        }

        binding.chipFolderSortName.setOnClickListener {
            currentSort = if (currentSort == SortOption.NAME_ASC) SortOption.NAME_DESC else SortOption.NAME_ASC
            binding.chipFolderSortName.text = if (currentSort == SortOption.NAME_ASC) "A–Z" else "Z–A"
            applySort()
        }

        binding.chipFolderSortSize.setOnClickListener {
            currentSort = if (currentSort == SortOption.SIZE_DESC) SortOption.SIZE_ASC else SortOption.SIZE_DESC
            binding.chipFolderSortSize.text = if (currentSort == SortOption.SIZE_DESC) "Size ↓" else "Size ↑"
            applySort()
        }
    }

    private fun loadFolderMedia() {
        lifecycleScope.launch {
            rawFiles = if (isVideo) {
                repository.getVideosInFolder(folderPath)
            } else {
                repository.getMusicInFolder(folderPath)
            }
            binding.tvFolderMediaCount.text = "${rawFiles.size} ${if (isVideo) "videos" else "tracks"}"
            applySort()
            binding.tvEmptyFolderMedia.visibility = if (rawFiles.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun applySort() {
        val sorted = repository.sortFiles(rawFiles, currentSort)
        videoAdapter?.submitList(sorted.map { com.clean.files.data.model.VideoTimelineItem.Video(it) })
        listAdapter?.submitList(sorted)
    }

    private fun handleAction(item: FileItem, action: RecentsAdapter.ActionType) {
        when (action) {
            RecentsAdapter.ActionType.OPEN -> FileUtils.openFile(this, item)
            RecentsAdapter.ActionType.OPEN_WITH -> FileUtils.openWith(this, item)
            RecentsAdapter.ActionType.SHARE -> FileUtils.shareFile(this, item)
            RecentsAdapter.ActionType.CUT -> {
                com.clean.files.core.utils.FileClipboard.setClipboard(listOf(item), com.clean.files.core.utils.FileClipboard.Mode.CUT)
                Toast.makeText(this, "Cut: ${item.name}", Toast.LENGTH_SHORT).show()
            }
            RecentsAdapter.ActionType.COPY -> {
                com.clean.files.core.utils.FileClipboard.setClipboard(listOf(item), com.clean.files.core.utils.FileClipboard.Mode.COPY)
                Toast.makeText(this, "Copied: ${item.name}", Toast.LENGTH_SHORT).show()
            }
            RecentsAdapter.ActionType.COMPRESS -> {
                val file = java.io.File(item.path)
                val defaultZipName = "${item.name.substringBeforeLast('.')}.zip"
                val input = EditText(this).apply { setText(defaultZipName) }
                AlertDialog.Builder(this)
                    .setTitle("Compress to ZIP")
                    .setView(input)
                    .setPositiveButton("Compress") { _, _ ->
                        val zipName = input.text.toString().trim().ifEmpty { defaultZipName }
                        val targetZip = java.io.File(file.parentFile ?: filesDir, if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip")
                        lifecycleScope.launch {
                            Toast.makeText(this@FolderMediaActivity, "Compressing...", Toast.LENGTH_SHORT).show()
                            val success = repository.compressFiles(listOf(item), targetZip)
                            if (success) {
                                Toast.makeText(this@FolderMediaActivity, "Compressed to ${targetZip.name}", Toast.LENGTH_SHORT).show()
                                loadFolderMedia()
                            } else {
                                Toast.makeText(this@FolderMediaActivity, "Compression failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            RecentsAdapter.ActionType.EXTRACT -> {
                val file = java.io.File(item.path)
                val destDir = java.io.File(file.parentFile ?: filesDir, item.name.substringBeforeLast('.'))
                lifecycleScope.launch {
                    Toast.makeText(this@FolderMediaActivity, "Extracting...", Toast.LENGTH_SHORT).show()
                    val success = repository.extractArchive(item, destDir)
                    if (success) {
                        Toast.makeText(this@FolderMediaActivity, "Extracted to ${destDir.name}", Toast.LENGTH_SHORT).show()
                        loadFolderMedia()
                    } else {
                        Toast.makeText(this@FolderMediaActivity, "Extraction failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            RecentsAdapter.ActionType.SET_AS_RINGTONE -> {
                com.clean.files.core.utils.RingtoneHelper.showSetAsRingtoneDialog(this, item)
            }
            RecentsAdapter.ActionType.RENAME -> {
                val input = EditText(this).apply { setText(item.name) }
                AlertDialog.Builder(this)
                    .setTitle(R.string.action_rename)
                    .setView(input)
                    .setPositiveButton(R.string.save) { _, _ ->
                        val newName = input.text.toString().trim()
                        if (newName.isNotEmpty() && newName != item.name) {
                            lifecycleScope.launch {
                                if (repository.renameFile(item, newName)) {
                                    Toast.makeText(this@FolderMediaActivity, "Renamed", Toast.LENGTH_SHORT).show()
                                    loadFolderMedia()
                                }
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            RecentsAdapter.ActionType.DELETE -> {
                AlertDialog.Builder(this)
                    .setTitle(R.string.action_delete)
                    .setMessage(R.string.delete_confirm_msg)
                    .setPositiveButton(R.string.action_delete) { _, _ ->
                        lifecycleScope.launch {
                            if (repository.deleteFile(item)) {
                                Toast.makeText(this@FolderMediaActivity, "Deleted", Toast.LENGTH_SHORT).show()
                                loadFolderMedia()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            RecentsAdapter.ActionType.DETAILS -> {
                val details = """
                    Name: ${item.name}
                    Path: ${item.path}
                    Size: ${FileUtils.formatBytes(item.size)}
                    Modified: ${FileUtils.formatDate(item.dateModified)}
                """.trimIndent()
                AlertDialog.Builder(this)
                    .setTitle(R.string.action_details)
                    .setMessage(details)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }
}
