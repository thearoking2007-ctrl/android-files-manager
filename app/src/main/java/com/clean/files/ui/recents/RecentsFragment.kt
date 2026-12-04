package com.clean.files.ui.recents

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.clean.files.R
import com.clean.files.core.utils.DragSelectTouchListener
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.FragmentRecentsBinding
import com.clean.files.ui.category.CategoryFilesActivity
import com.clean.files.ui.explorer.StorageExplorerActivity
import kotlinx.coroutines.launch

class RecentsFragment : Fragment() {

    private var _binding: FragmentRecentsBinding? = null
    private val binding get() = _binding!!

    private lateinit var repository: FileRepository
    private lateinit var adapter: RecentsAdapter
    private lateinit var dragSelectTouchListener: DragSelectTouchListener
    private var backCallback: OnBackPressedCallback? = null

    private var rawFiles = listOf<FileItem>()
    private var currentSort = SortOption.DATE_DESC

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRecentsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = FileRepository(requireContext())

        setupRecyclerView()
        setupListeners()
        setupSelectionListeners()
        setupBackHandler()
        loadData()
    }

    private fun setupRecyclerView() {
        adapter = RecentsAdapter(
            onStorageDriveClick = { drive ->
                val intent = Intent(requireContext(), StorageExplorerActivity::class.java).apply {
                    putExtra(StorageExplorerActivity.EXTRA_ROOT_PATH, drive.path)
                    putExtra(StorageExplorerActivity.EXTRA_DRIVE_NAME, drive.name)
                }
                startActivity(intent)
            },
            onCategoryClick = { category ->
                val intent = Intent(requireContext(), CategoryFilesActivity::class.java).apply {
                    putExtra(CategoryFilesActivity.EXTRA_CATEGORY, category.name)
                }
                startActivity(intent)
            },
            onSortClick = { sortOption ->
                currentSort = sortOption
                applySort()
            },
            onFileClick = { fileItem ->
                FileUtils.openFile(requireContext(), fileItem)
            },
            onFileAction = { fileItem, action ->
                handleFileAction(fileItem, action)
            },
            onFileLongClick = { _, position ->
                updateSelectionUI(adapter.selectedItemIds.size)
                dragSelectTouchListener.startDragSelection(position)
            },
            onSelectionCountChanged = { count ->
                updateSelectionUI(count)
            }
        )

        val layoutManager = object : LinearLayoutManager(requireContext()) {
            override fun requestChildRectangleOnScreen(
                parent: androidx.recyclerview.widget.RecyclerView,
                child: View,
                rect: android.graphics.Rect,
                immediate: Boolean,
                focusedChildVisible: Boolean
            ): Boolean {
                return false
            }
        }

        binding.recyclerRecents.apply {
            this.layoutManager = layoutManager
            setHasFixedSize(true)
            setItemViewCacheSize(25)
            this.adapter = this@RecentsFragment.adapter
        }

        dragSelectTouchListener = DragSelectTouchListener(
            onSelectRange = { from, to, selected ->
                adapter.selectRange(from, to, selected)
            }
        )
        dragSelectTouchListener.attachToRecyclerView(binding.recyclerRecents)
    }

    private fun setupListeners() {
        binding.swipeRefresh.setOnRefreshListener {
            loadData()
        }
    }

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

        binding.btnSelectionSelectAll.setOnClickListener {
            if (adapter.selectedItemIds.size == rawFiles.size) {
                adapter.exitSelectionMode()
                updateSelectionUI(0)
            } else {
                adapter.selectAll(rawFiles)
                updateSelectionUI(rawFiles.size)
            }
        }

        binding.btnSelectionShare.setOnClickListener {
            shareSelectedFiles()
        }

        binding.btnSelectionDelete.setOnClickListener {
            deleteSelectedFiles()
        }
    }

    private fun updateSelectionUI(count: Int) {
        val b = _binding ?: return
        if (count > 0 && adapter.isSelectionMode) {
            b.layoutSelectionHeader.visibility = View.VISIBLE
            b.tvSelectionCount.text = "$count selected"
            backCallback?.isEnabled = true
        } else {
            b.layoutSelectionHeader.visibility = View.GONE
            backCallback?.isEnabled = false
        }
    }

    private fun shareSelectedFiles() {
        val selectedFiles = adapter.getSelectedFiles(rawFiles)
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
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share ${selectedFiles.size} Files"))
    }

    private fun deleteSelectedFiles() {
        val selectedFiles = adapter.getSelectedFiles(rawFiles)
        if (selectedFiles.isEmpty()) return

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_delete)
            .setMessage("Delete ${selectedFiles.size} selected items permanently?")
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    var deletedCount = 0
                    for (file in selectedFiles) {
                        if (repository.deleteFile(file)) {
                            deletedCount++
                        }
                    }
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                    Toast.makeText(requireContext(), "Deleted $deletedCount files", Toast.LENGTH_SHORT).show()
                    loadData()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun loadData() {
        val b = _binding ?: return
        b.swipeRefresh.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val drives = repository.getStorageDrives()
                if (_binding != null) {
                    adapter.updateStorageDrives(drives)
                }

                rawFiles = repository.getRecentFiles()
                if (_binding != null) {
                    applySort(forceScrollToTop = true)
                    b.swipeRefresh.isRefreshing = false
                    b.layoutEmpty.visibility = if (rawFiles.isEmpty()) View.VISIBLE else View.GONE
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }

    private fun applySort(forceScrollToTop: Boolean = false) {
        if (_binding == null) return
        val sorted = repository.sortFiles(rawFiles, currentSort)
        adapter.submitList(sorted) {
            if (forceScrollToTop) {
                binding.recyclerRecents.scrollToPosition(0)
            }
        }
    }

    private fun handleFileAction(item: FileItem, action: RecentsAdapter.ActionType) {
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
                                loadData()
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
                        loadData()
                    } else {
                        Toast.makeText(requireContext(), "Extraction failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            RecentsAdapter.ActionType.SET_AS_RINGTONE -> {
                com.clean.files.core.utils.RingtoneHelper.showSetAsRingtoneDialog(requireContext(), item)
            }
            RecentsAdapter.ActionType.RENAME -> showRenameDialog(item)
            RecentsAdapter.ActionType.DELETE -> showDeleteDialog(item)
            RecentsAdapter.ActionType.DETAILS -> showDetailsDialog(item)
        }
    }

    private fun showRenameDialog(item: FileItem) {
        val input = EditText(requireContext()).apply {
            setText(item.name)
            setSelection(item.name.lastIndexOf('.').takeIf { it > 0 } ?: item.name.length)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_rename)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && newName != item.name) {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val success = repository.renameFile(item, newName)
                        if (success) {
                            Toast.makeText(requireContext(), "Renamed successfully", Toast.LENGTH_SHORT).show()
                            loadData()
                        } else {
                            Toast.makeText(requireContext(), "Rename failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDeleteDialog(item: FileItem) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_delete)
            .setMessage(R.string.delete_confirm_msg)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val success = repository.deleteFile(item)
                    if (success) {
                        Toast.makeText(requireContext(), "File deleted", Toast.LENGTH_SHORT).show()
                        loadData()
                    } else {
                        Toast.makeText(requireContext(), "Delete failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDetailsDialog(item: FileItem) {
        val details = """
            Name: ${item.name}
            Path: ${item.path}
            Size: ${FileUtils.formatBytes(item.size)}
            Modified: ${FileUtils.formatDate(item.dateModified)}
            MIME Type: ${item.mimeType}
        """.trimIndent()

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_details)
            .setMessage(details)
            .setPositiveButton("OK", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
