package com.clean.files.ui.photos

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.PhotoTimelineItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.FragmentPhotosBinding
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PhotosFragment : Fragment() {

    private var _binding: FragmentPhotosBinding? = null
    private val binding get() = _binding!!

    private lateinit var repository: FileRepository
    private lateinit var adapter: PhotosAdapter

    private var rawPhotos = listOf<FileItem>()
    private var currentSort = SortOption.DATE_DESC

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPhotosBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = FileRepository(requireContext())

        setupRecyclerView()
        setupSortChips()

        binding.swipeRefreshPhotos.setOnRefreshListener {
            loadPhotos()
        }

        loadPhotos()
    }

    private lateinit var dragSelectTouchListener: com.clean.files.core.utils.DragSelectTouchListener

    private fun setupRecyclerView() {
        adapter = PhotosAdapter(
            onPhotoClick = { photoItem ->
                com.clean.files.core.utils.MediaViewerManager.photoList = rawPhotos
                com.clean.files.core.utils.MediaViewerManager.currentPhotoIndex = rawPhotos.indexOfFirst { it.id == photoItem.id }.coerceAtLeast(0)
                FileUtils.openFile(requireContext(), photoItem)
            },
            onPhotoLongClick = { _, position ->
                updateSelectionUI(adapter.selectedItemIds.size)
                dragSelectTouchListener.startDragSelection(position)
            },
            onSelectionCountChanged = { count ->
                updateSelectionUI(count)
            }
        )

        dragSelectTouchListener = com.clean.files.core.utils.DragSelectTouchListener(
            onSelectRange = { from, to, selected ->
                adapter.selectRange(from, to, selected)
            }
        )
        dragSelectTouchListener.attachToRecyclerView(binding.recyclerPhotos)

        setupSelectionListeners()
        setupBackHandler()

        val pool = androidx.recyclerview.widget.RecyclerView.RecycledViewPool().apply {
            setMaxRecycledViews(PhotosAdapter.VIEW_TYPE_PHOTO, 50)
            setMaxRecycledViews(PhotosAdapter.VIEW_TYPE_HEADER, 15)
        }

        val gridLayoutManager = GridLayoutManager(requireContext(), 3).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    return if (adapter.getItemViewType(position) == PhotosAdapter.VIEW_TYPE_HEADER) {
                        3 // Date Header occupies full width
                    } else {
                        1 // Photo item occupies 1 column
                    }
                }
            }
            isItemPrefetchEnabled = true
            initialPrefetchItemCount = 15 // Prefetch 5 rows ahead of user scroll
        }

        binding.recyclerPhotos.apply {
            setRecycledViewPool(pool)
            layoutManager = gridLayoutManager
            setHasFixedSize(true)
            setItemViewCacheSize(40) // Tuned for 8GB device
            (itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false
            this.adapter = this@PhotosFragment.adapter
        }
    }

    private fun setupSortChips() {
        binding.chipPhotosSortDate.setOnClickListener {
            currentSort = if (currentSort == SortOption.DATE_DESC) SortOption.DATE_ASC else SortOption.DATE_DESC
            binding.chipPhotosSortDate.text = if (currentSort == SortOption.DATE_DESC) "Date ↓" else "Date ↑"
            applySortAndGrouping()
        }

        binding.chipPhotosSortName.setOnClickListener {
            currentSort = if (currentSort == SortOption.NAME_ASC) SortOption.NAME_DESC else SortOption.NAME_ASC
            binding.chipPhotosSortName.text = if (currentSort == SortOption.NAME_ASC) "A–Z" else "Z–A"
            applySortAndGrouping()
        }

        binding.chipPhotosSortSize.setOnClickListener {
            currentSort = if (currentSort == SortOption.SIZE_DESC) SortOption.SIZE_ASC else SortOption.SIZE_DESC
            binding.chipPhotosSortSize.text = if (currentSort == SortOption.SIZE_DESC) "Size ↓" else "Size ↑"
            applySortAndGrouping()
        }
    }

    fun loadPhotos() {
        val b = _binding ?: return
        b.swipeRefreshPhotos.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                rawPhotos = repository.getPhotos()
                if (_binding != null) {
                    b.tvPhotosTotalCount.text = "${rawPhotos.size} photos"
                    applySortAndGrouping()
                    b.swipeRefreshPhotos.isRefreshing = false
                    b.tvEmptyPhotos.visibility = if (rawPhotos.isEmpty()) View.VISIBLE else View.GONE
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _binding?.swipeRefreshPhotos?.isRefreshing = false
            }
        }
    }

    private fun applySortAndGrouping() {
        if (_binding == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            val timelineItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val sorted = repository.sortFiles(rawPhotos, currentSort)
                val items = ArrayList<PhotoTimelineItem>(sorted.size + 150)

                if (currentSort == SortOption.DATE_DESC || currentSort == SortOption.DATE_ASC) {
                    val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

                    // Ultra-fast epoch-day grouping via integer division (86400s per day)
                    // Eliminates 4,000 redundant Date/Calendar allocations on the main thread
                    val grouped = sorted.groupBy { it.dateModified / 86400L }

                    for ((_, photosInDay) in grouped) {
                        val firstPhotoTime = photosInDay.first().dateModified * 1000
                        val dateTitle = when {
                            DateUtils.isToday(firstPhotoTime) -> "Today"
                            DateUtils.isToday(firstPhotoTime + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
                            else -> dateFormat.format(Date(firstPhotoTime))
                        }

                        items.add(PhotoTimelineItem.DateHeader(dateTitle, photosInDay.size, photosInDay.map { it.id }))
                        for (p in photosInDay) {
                            items.add(PhotoTimelineItem.Photo(p))
                        }
                    }
                } else {
                    for (p in sorted) {
                        items.add(PhotoTimelineItem.Photo(p))
                    }
                }
                items
            }

            if (_binding != null) {
                adapter.submitList(timelineItems)
            }
        }
    }

    private var backCallback: OnBackPressedCallback? = null

    private fun setupBackHandler() {
        backCallback?.remove()
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (adapter.isSelectionMode) {
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                }
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback!!)
    }

    private fun setupSelectionListeners() {
        binding.btnSelectionClose.setOnClickListener {
            adapter.exitSelectionMode()
            updateSelectionUI(0)
        }

        // Fix: SelectAll toggles correctly — selects all when not all selected, deselects when all selected
        binding.btnSelectionSelectAll.setOnClickListener {
            if (adapter.selectedItemIds.size == rawPhotos.size) {
                adapter.exitSelectionMode()
                updateSelectionUI(0)
            } else {
                adapter.selectAll(rawPhotos) // Now sets isSelectionMode = true internally
                updateSelectionUI(rawPhotos.size)
            }
        }

        binding.btnSelectionShare.setOnClickListener {
            shareSelectedPhotos()
        }

        binding.btnSelectionDelete.setOnClickListener {
            deleteSelectedPhotos()
        }

        binding.btnSelectionMove.setOnClickListener {
            moveSelectedPhotos()
        }

        // Fix: Added Copy button listener (button added to layout below)
        binding.btnSelectionCopy.setOnClickListener {
            copySelectedPhotos()
        }
    }

    private fun updateSelectionUI(count: Int) {
        val b = _binding ?: return
        if (count > 0 && adapter.isSelectionMode) {
            b.layoutNormalHeader.visibility = View.GONE
            b.layoutSelectionHeader.visibility = View.VISIBLE
            b.tvSelectionCount.text = "$count selected"
            backCallback?.isEnabled = true
        } else {
            b.layoutSelectionHeader.visibility = View.GONE
            b.layoutNormalHeader.visibility = View.VISIBLE
            backCallback?.isEnabled = false
        }
    }

    private fun shareSelectedPhotos() {
        val selectedFiles = adapter.getSelectedFiles(rawPhotos)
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
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share ${selectedFiles.size} photos"))
    }

    /**
     * Fix: Bulk deletion with proper error reporting.
     * Tries MediaStore delete (handles Android 10+), falls back to File.delete().
     * Reports partial failure count in the toast.
     */
    private fun deleteSelectedPhotos() {
        val selectedFiles = adapter.getSelectedFiles(rawPhotos)
        if (selectedFiles.isEmpty()) return

        AlertDialog.Builder(requireContext())
            .setTitle("Delete ${selectedFiles.size} photo${if (selectedFiles.size > 1) "s" else ""}?")
            .setMessage("This will permanently delete the selected photo${if (selectedFiles.size > 1) "s" else ""} from your device.")
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    var successCount = 0
                    var failCount = 0
                    for (file in selectedFiles) {
                        if (repository.deleteFile(file)) {
                            successCount++
                        } else {
                            failCount++
                        }
                    }
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                    val msg = if (failCount == 0) {
                        "Deleted $successCount photo${if (successCount > 1) "s" else ""}"
                    } else {
                        "Deleted $successCount, failed $failCount (permission denied)"
                    }
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    // Small delay before reload to let MediaStore rescan settle
                    kotlinx.coroutines.delay(400)
                    loadPhotos()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Fix: Move uses FileRepository.moveFiles() (handles cross-volume copy+delete fallback)
     * and MediaScannerConnection to update both source and destination listings.
     * Destination picker is now a navigable folder browser.
     */
    private fun moveSelectedPhotos() {
        val selectedFiles = adapter.getSelectedFiles(rawPhotos)
        if (selectedFiles.isEmpty()) return

        showFolderPickerDialog("Move ${selectedFiles.size} photo${if (selectedFiles.size > 1) "s" else ""} to:") { destDir ->
            viewLifecycleOwner.lifecycleScope.launch {
                val movedCount = repository.moveFiles(selectedFiles, destDir)
                adapter.exitSelectionMode()
                updateSelectionUI(0)
                val msg = if (movedCount == selectedFiles.size) {
                    "Moved $movedCount photo${if (movedCount > 1) "s" else ""} to ${destDir.name}"
                } else {
                    "Moved $movedCount of ${selectedFiles.size} to ${destDir.name}"
                }
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                kotlinx.coroutines.delay(400)
                loadPhotos()
            }
        }
    }

    /**
     * Fix: Copy action (previously missing entirely from Photos).
     * Uses FileRepository.copyFiles() with MediaStore rescan.
     */
    private fun copySelectedPhotos() {
        val selectedFiles = adapter.getSelectedFiles(rawPhotos)
        if (selectedFiles.isEmpty()) return

        showFolderPickerDialog("Copy ${selectedFiles.size} photo${if (selectedFiles.size > 1) "s" else ""} to:") { destDir ->
            viewLifecycleOwner.lifecycleScope.launch {
                val copiedCount = repository.copyFiles(selectedFiles, destDir)
                adapter.exitSelectionMode()
                updateSelectionUI(0)
                val msg = if (copiedCount == selectedFiles.size) {
                    "Copied $copiedCount photo${if (copiedCount > 1) "s" else ""} to ${destDir.name}"
                } else {
                    "Copied $copiedCount of ${selectedFiles.size} to ${destDir.name}"
                }
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Navigable folder picker that starts at internal storage root
     * and lets the user drill into any subfolder or create a new one.
     */
    private fun showFolderPickerDialog(title: String, onFolderSelected: (File) -> Unit) {
        val rootDir = Environment.getExternalStorageDirectory()
        showFolderBrowserDialog(title, rootDir, onFolderSelected)
    }

    private fun showFolderBrowserDialog(title: String, currentDir: File, onFolderSelected: (File) -> Unit) {
        val ctx = requireContext()

        // Build entry list: [Select this folder] + [.. Parent] + subfolders
        val entries = mutableListOf<String>()
        val entryDirs = mutableListOf<File?>()

        entries.add("✅  Select \"${currentDir.name}\"")
        entryDirs.add(null) // null = select current

        if (currentDir.parentFile != null && currentDir != Environment.getExternalStorageDirectory()) {
            entries.add("⬆️  .. (Go up)")
            entryDirs.add(currentDir.parentFile)
        }

        val subDirs = try {
            currentDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        } catch (e: SecurityException) { emptyList() }

        for (sub in subDirs) {
            entries.add("📁  ${sub.name}")
            entryDirs.add(sub)
        }

        entries.add("➕  Create new folder here")
        entryDirs.add(currentDir) // special: new folder creation

        AlertDialog.Builder(ctx)
            .setTitle(title + "\n${currentDir.absolutePath}")
            .setItems(entries.toTypedArray()) { _, which ->
                when {
                    which == 0 -> {
                        // Select current folder
                        onFolderSelected(currentDir)
                    }
                    entryDirs[which] == null -> {
                        // Shouldn't happen
                    }
                    which == entries.size - 1 -> {
                        // Create new folder
                        val input = EditText(ctx).apply {
                            hint = "New folder name"
                            setPadding(48, 32, 48, 16)
                        }
                        AlertDialog.Builder(ctx)
                            .setTitle("Create Folder")
                            .setView(input)
                            .setPositiveButton("Create") { _, _ ->
                                val name = input.text.toString().trim()
                                if (name.isNotEmpty()) {
                                    val newDir = File(currentDir, name)
                                    if (newDir.mkdirs() || newDir.exists()) {
                                        onFolderSelected(newDir)
                                    } else {
                                        Toast.makeText(ctx, "Failed to create folder", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            .setNegativeButton(R.string.cancel) { _, _ ->
                                showFolderBrowserDialog(title, currentDir, onFolderSelected)
                            }
                            .show()
                    }
                    else -> {
                        // Navigate into subfolder or up
                        val nextDir = entryDirs[which]!!
                        showFolderBrowserDialog(title, nextDir, onFolderSelected)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        backCallback?.remove()
        super.onDestroyView()
        _binding = null
    }
}
