package com.clean.files.ui.explorer

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.clean.files.R
import com.clean.files.core.utils.FileClipboard
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.ActivityStorageExplorerBinding
import com.clean.files.ui.common.FileListAdapter
import com.clean.files.ui.recents.RecentsAdapter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Stack

class StorageExplorerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROOT_PATH = "EXTRA_ROOT_PATH"
        const val EXTRA_DRIVE_NAME = "EXTRA_DRIVE_NAME"
    }

    private lateinit var binding: ActivityStorageExplorerBinding
    private lateinit var repository: FileRepository
    private lateinit var adapter: FileListAdapter

    private var rootPath: String = ""
    private var driveName: String = "Storage"
    private var currentPath: String = ""
    private val pathStack = Stack<String>()
    private var currentSort = SortOption.NAME_ASC
    private var rawFiles = listOf<FileItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStorageExplorerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = FileRepository(this)
        rootPath = intent.getStringExtra(EXTRA_ROOT_PATH) ?: ""
        driveName = intent.getStringExtra(EXTRA_DRIVE_NAME) ?: "Storage"
        currentPath = rootPath

        binding.toolbarExplorer.title = driveName
        binding.toolbarExplorer.setNavigationOnClickListener { handleBackNavigation() }

        setupRecyclerView()
        setupListeners()
        setupBackHandler()

        loadFolder(currentPath)
    }

    private lateinit var dragSelectTouchListener: com.clean.files.core.utils.DragSelectTouchListener

    private fun setupRecyclerView() {
        adapter = FileListAdapter(
            onFileClick = { item ->
                if (adapter.isSelectionMode) {
                    adapter.toggleSelection(item)
                } else if (item.isDirectory) {
                    navigateTo(item.path)
                } else {
                    FileUtils.openFile(this, item)
                }
            },
            onFileAction = { item, action ->
                handleFileAction(item, action)
            },
            onFileLongClick = { item, pos ->
                // NOTE: FileListAdapter.onLongClickListener already calls enterSelectionMode(item)
                // internally before invoking this callback. We only need to update the UI
                // count and start drag-selection here.
                updateSelectionUI(adapter.selectedItemIds.size)
                dragSelectTouchListener.startDragSelection(pos)
            },
            onSelectionCountChanged = { count ->
                updateSelectionUI(count)
            }
        )

        binding.recyclerExplorer.layoutManager = LinearLayoutManager(this)
        binding.recyclerExplorer.adapter = adapter

        dragSelectTouchListener = com.clean.files.core.utils.DragSelectTouchListener(
            onSelectRange = { from, to, selected ->
                adapter.selectRange(from, to, selected)
            }
        )
        dragSelectTouchListener.attachToRecyclerView(binding.recyclerExplorer)
    }

    override fun onResume() {
        super.onResume()
        updatePasteButton()
    }

    private fun setupListeners() {
        binding.swipeRefreshExplorer.setOnRefreshListener {
            loadFolder(currentPath)
        }

        binding.btnCreateFolder.setOnClickListener {
            showCreateFolderDialog()
        }

        binding.btnExplorerSort.setOnClickListener {
            showSortDialog()
        }

        // Normal mode three-dot overflow
        binding.btnExplorerOverflow.setOnClickListener { view ->
            showNormalOverflowMenu(view)
        }

        binding.btnExplorerPaste.setOnClickListener {
            handlePaste()
        }

        // Selection header buttons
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

        // Selection mode three-dot overflow
        binding.btnSelectionOverflow.setOnClickListener { view ->
            showSelectionOverflowMenu(view)
        }
    }

    // ─── Selection UI ────────────────────────────────────────────────────────────

    private fun updateSelectionUI(count: Int) {
        if (count > 0 && adapter.isSelectionMode) {
            binding.layoutSelectionHeader.visibility = View.VISIBLE
            binding.tvSelectionCount.text = "$count selected"
        } else {
            binding.layoutSelectionHeader.visibility = View.GONE
        }
        updatePasteButton()
    }

    // ─── Overflow Menus ──────────────────────────────────────────────────────────

    /**
     * Normal browsing mode overflow — quick access to common options.
     */
    private fun showNormalOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        var order = 0
        popup.menu.add(0, 1, order++, "📁  New Folder")
        popup.menu.add(0, 2, order++, "↕  Sort…")
        if (FileClipboard.hasItems()) {
            val label = if (FileClipboard.mode == FileClipboard.Mode.CUT) "✂  Paste (Move)" else "📋  Paste (Copy)"
            popup.menu.add(0, 3, order++, label)
        }
        popup.menu.add(0, 4, order++, "☑  Select All")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showCreateFolderDialog()
                2 -> showSortDialog()
                3 -> handlePaste()
                4 -> {
                    adapter.selectAll(rawFiles)
                    updateSelectionUI(rawFiles.size)
                }
            }
            true
        }
        popup.show()
    }

    /**
     * Selection mode overflow — all bulk actions for selected items.
     */
    private fun showSelectionOverflowMenu(anchor: View) {
        val selected = adapter.getSelectedFiles(rawFiles)
        if (selected.isEmpty()) {
            Toast.makeText(this, "No items selected", Toast.LENGTH_SHORT).show()
            return
        }

        val popup = PopupMenu(this, anchor)
        var order = 0

        popup.menu.add(0, 10, order++, "🗑  Delete (${selected.size} items)")
        popup.menu.add(0, 11, order++, "✂  Cut  (${selected.size} items)")
        popup.menu.add(0, 12, order++, "📋  Copy  (${selected.size} items)")

        if (FileClipboard.hasItems()) {
            val label = if (FileClipboard.mode == FileClipboard.Mode.CUT) "📂  Paste here (Move)" else "📂  Paste here (Copy)"
            popup.menu.add(0, 13, order++, label)
        }

        popup.menu.add(0, 14, order++, "📦  Compress to ZIP")

        // Rename is only sensible for a single selection
        if (selected.size == 1) {
            popup.menu.add(0, 15, order++, "✏  Rename")
        } else {
            popup.menu.add(0, 15, order++, "✏  Rename  (select 1 item)")
                .isEnabled = false
        }

        popup.menu.add(0, 16, order++, "☑  Select All")
        popup.menu.add(0, 17, order++, "☐  Deselect All")
        popup.menu.add(0, 18, order++, "✕  Cancel Selection")

        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                10 -> bulkDelete(selected)
                11 -> bulkCut(selected)
                12 -> bulkCopy(selected)
                13 -> handlePaste()
                14 -> bulkCompress(selected)
                15 -> if (selected.size == 1) handleFileAction(selected.first(), RecentsAdapter.ActionType.RENAME)
                16 -> {
                    adapter.selectAll(rawFiles)
                    updateSelectionUI(rawFiles.size)
                }
                17 -> {
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                }
                18 -> {
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                }
            }
            true
        }
        popup.show()
    }

    // ─── Bulk Operations ─────────────────────────────────────────────────────────

    private fun bulkDelete(selected: List<FileItem>) {
        val count = selected.size
        val label = if (count == 1) "\"${selected.first().name}\"" else "$count items"
        AlertDialog.Builder(this)
            .setTitle("Delete $label?")
            .setMessage("This will permanently delete the selected item${if (count > 1) "s" else ""} and any subfolders.")
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
                    binding.swipeRefreshExplorer.isRefreshing = true
                    val (successCount, failCount) = repository.deleteFiles(selected)
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                    val msg = when {
                        failCount == 0 -> "Deleted $successCount item${if (successCount > 1) "s" else ""}"
                        successCount == 0 -> "Delete failed — permission denied"
                        else -> "Deleted $successCount, failed $failCount (permission denied)"
                    }
                    Toast.makeText(this@StorageExplorerActivity, msg, Toast.LENGTH_LONG).show()
                    delay(300) // Let MediaStore settle
                    loadFolder(currentPath)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun bulkCut(selected: List<FileItem>) {
        FileClipboard.setClipboard(selected, FileClipboard.Mode.CUT)
        adapter.exitSelectionMode()
        updateSelectionUI(0)
        Toast.makeText(this, "Cut ${selected.size} item${if (selected.size > 1) "s" else ""} — navigate to destination and Paste", Toast.LENGTH_LONG).show()
        updatePasteButton()
    }

    private fun bulkCopy(selected: List<FileItem>) {
        FileClipboard.setClipboard(selected, FileClipboard.Mode.COPY)
        adapter.exitSelectionMode()
        updateSelectionUI(0)
        Toast.makeText(this, "Copied ${selected.size} item${if (selected.size > 1) "s" else ""} — navigate to destination and Paste", Toast.LENGTH_LONG).show()
        updatePasteButton()
    }

    private fun bulkCompress(selected: List<FileItem>) {
        val defaultName = if (selected.size == 1) {
            selected.first().name.substringBeforeLast('.')
        } else {
            "Archive_${System.currentTimeMillis()}"
        }
        val input = EditText(this).apply {
            setText(defaultName)
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("Compress ${selected.size} item${if (selected.size > 1) "s" else ""} to ZIP")
            .setView(input)
            .setPositiveButton("Compress") { _, _ ->
                val zipName = input.text.toString().trim().ifEmpty { defaultName }
                val targetZip = File(currentPath, if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip")
                lifecycleScope.launch {
                    Toast.makeText(this@StorageExplorerActivity, "Compressing…", Toast.LENGTH_SHORT).show()
                    val success = repository.compressFiles(selected, targetZip)
                    if (success) {
                        Toast.makeText(this@StorageExplorerActivity, "Compressed → ${targetZip.name}", Toast.LENGTH_SHORT).show()
                        adapter.exitSelectionMode()
                        updateSelectionUI(0)
                        loadFolder(currentPath)
                    } else {
                        Toast.makeText(this@StorageExplorerActivity, "Compression failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ─── Paste ───────────────────────────────────────────────────────────────────

    private fun updatePasteButton() {
        if (FileClipboard.hasItems()) {
            val count = FileClipboard.count()
            val action = if (FileClipboard.mode == FileClipboard.Mode.CUT) "Move" else "Copy"
            binding.btnExplorerPaste.text = "📋 Paste ($count items • $action)"
            binding.btnExplorerPaste.visibility = View.VISIBLE
        } else {
            binding.btnExplorerPaste.visibility = View.GONE
        }
    }

    private fun handlePaste() {
        val items = FileClipboard.getItems()
        val mode = FileClipboard.mode ?: return
        if (items.isEmpty()) return

        // Prevent copying a folder into itself
        val targetDir = File(currentPath)
        val selfCopy = items.any { item ->
            item.isDirectory && (currentPath.startsWith(item.path) || currentPath == item.path)
        }
        if (selfCopy) {
            Toast.makeText(this, "Cannot paste a folder into itself or one of its subfolders", Toast.LENGTH_LONG).show()
            return
        }

        lifecycleScope.launch {
            Toast.makeText(this@StorageExplorerActivity, "Pasting…", Toast.LENGTH_SHORT).show()
            val count = if (mode == FileClipboard.Mode.CUT) {
                val moved = repository.moveFiles(items, targetDir)
                if (moved > 0) FileClipboard.clear()
                moved
            } else {
                repository.copyFiles(items, targetDir)
            }
            val verb = if (mode == FileClipboard.Mode.CUT) "Moved" else "Copied"
            Toast.makeText(this@StorageExplorerActivity, "$verb $count item${if (count > 1) "s" else ""}", Toast.LENGTH_SHORT).show()
            updatePasteButton()
            loadFolder(currentPath)
        }
    }

    // ─── Navigation ──────────────────────────────────────────────────────────────

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (adapter.isSelectionMode) {
                    adapter.exitSelectionMode()
                    updateSelectionUI(0)
                } else {
                    handleBackNavigation()
                }
            }
        })
    }

    private fun handleBackNavigation() {
        if (!pathStack.isEmpty()) {
            currentPath = pathStack.pop()
            loadFolder(currentPath)
        } else {
            finish()
        }
    }

    private fun navigateTo(path: String) {
        if (adapter.isSelectionMode) {
            adapter.exitSelectionMode()
            updateSelectionUI(0)
        }
        pathStack.push(currentPath)
        currentPath = path
        loadFolder(currentPath)
    }

    private fun loadFolder(path: String) {
        updateBreadcrumbs(path)
        updatePasteButton()
        binding.swipeRefreshExplorer.isRefreshing = true

        lifecycleScope.launch {
            rawFiles = repository.getFolderContents(path)
            val sorted = repository.sortFiles(rawFiles, currentSort)
            adapter.submitList(sorted)
            binding.swipeRefreshExplorer.isRefreshing = false
            binding.tvEmptyFolder.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun updateBreadcrumbs(path: String) {
        val relPath = path.removePrefix(rootPath).trim('/')
        val breadcrumb = if (relPath.isEmpty()) {
            driveName
        } else {
            "$driveName > ${relPath.replace("/", " > ")}"
        }
        binding.tvBreadcrumbPath.text = breadcrumb
    }

    // ─── Dialogs ─────────────────────────────────────────────────────────────────

    private fun showCreateFolderDialog() {
        val input = EditText(this).apply {
            hint = "Folder name"
            setPadding(48, 32, 48, 16)
        }
        AlertDialog.Builder(this)
            .setTitle("Create New Folder")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    lifecycleScope.launch {
                        val success = repository.createFolder(currentPath, name)
                        if (success) {
                            Toast.makeText(this@StorageExplorerActivity, "Folder created", Toast.LENGTH_SHORT).show()
                            loadFolder(currentPath)
                        } else {
                            Toast.makeText(this@StorageExplorerActivity, "Failed to create folder", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showSortDialog() {
        val options = arrayOf(
            "Name (A–Z)",
            "Name (Z–A)",
            "Date (Newest)",
            "Date (Oldest)",
            "Size (Largest)",
            "Size (Smallest)",
            "Type (A–Z)",
            "Type (Z–A)"
        )
        AlertDialog.Builder(this)
            .setTitle("Sort By")
            .setItems(options) { _, which ->
                currentSort = when (which) {
                    0 -> SortOption.NAME_ASC
                    1 -> SortOption.NAME_DESC
                    2 -> SortOption.DATE_DESC
                    3 -> SortOption.DATE_ASC
                    4 -> SortOption.SIZE_DESC
                    5 -> SortOption.SIZE_ASC
                    6 -> SortOption.TYPE_ASC
                    7 -> SortOption.TYPE_DESC
                    else -> SortOption.NAME_ASC
                }
                adapter.submitList(repository.sortFiles(rawFiles, currentSort))
            }
            .show()
    }

    // ─── Single-item actions (from per-item three-dot menu) ───────────────────────

    private fun handleFileAction(item: FileItem, action: RecentsAdapter.ActionType) {
        when (action) {
            RecentsAdapter.ActionType.OPEN -> FileUtils.openFile(this, item)
            RecentsAdapter.ActionType.OPEN_WITH -> FileUtils.openWith(this, item)
            RecentsAdapter.ActionType.SHARE -> FileUtils.shareFile(this, item)

            RecentsAdapter.ActionType.CUT -> {
                FileClipboard.setClipboard(listOf(item), FileClipboard.Mode.CUT)
                Toast.makeText(this, "Cut: ${item.name}", Toast.LENGTH_SHORT).show()
                updatePasteButton()
            }

            RecentsAdapter.ActionType.COPY -> {
                FileClipboard.setClipboard(listOf(item), FileClipboard.Mode.COPY)
                Toast.makeText(this, "Copied: ${item.name}", Toast.LENGTH_SHORT).show()
                updatePasteButton()
            }

            RecentsAdapter.ActionType.COMPRESS -> {
                val defaultZipName = "${item.name.substringBeforeLast('.')}.zip"
                val input = EditText(this).apply { setText(defaultZipName) }
                AlertDialog.Builder(this)
                    .setTitle("Compress to ZIP")
                    .setView(input)
                    .setPositiveButton("Compress") { _, _ ->
                        val zipName = input.text.toString().trim().ifEmpty { defaultZipName }
                        val targetZip = File(currentPath, if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip")
                        lifecycleScope.launch {
                            Toast.makeText(this@StorageExplorerActivity, "Compressing…", Toast.LENGTH_SHORT).show()
                            val success = repository.compressFiles(listOf(item), targetZip)
                            if (success) {
                                Toast.makeText(this@StorageExplorerActivity, "Compressed successfully", Toast.LENGTH_SHORT).show()
                                loadFolder(currentPath)
                            } else {
                                Toast.makeText(this@StorageExplorerActivity, "Compression failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            RecentsAdapter.ActionType.EXTRACT -> {
                val destDir = File(currentPath, item.name.substringBeforeLast('.'))
                lifecycleScope.launch {
                    Toast.makeText(this@StorageExplorerActivity, "Extracting…", Toast.LENGTH_SHORT).show()
                    val success = repository.extractArchive(item, destDir)
                    if (success) {
                        Toast.makeText(this@StorageExplorerActivity, "Extracted to ${destDir.name}", Toast.LENGTH_SHORT).show()
                        loadFolder(currentPath)
                    } else {
                        Toast.makeText(this@StorageExplorerActivity, "Extraction failed", Toast.LENGTH_SHORT).show()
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
                                val success = repository.renameFile(item, newName)
                                if (success) {
                                    Toast.makeText(this@StorageExplorerActivity, "Renamed to $newName", Toast.LENGTH_SHORT).show()
                                    loadFolder(currentPath)
                                } else {
                                    Toast.makeText(this@StorageExplorerActivity, "Rename failed — file may be in use", Toast.LENGTH_LONG).show()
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
                    .setMessage(
                        if (item.isDirectory)
                            "Delete folder \"${item.name}\" and all its contents permanently?"
                        else
                            "Delete \"${item.name}\" permanently?"
                    )
                    .setPositiveButton(R.string.action_delete) { _, _ ->
                        lifecycleScope.launch {
                            val success = repository.deleteFile(item)
                            if (success) {
                                Toast.makeText(this@StorageExplorerActivity, "Deleted", Toast.LENGTH_SHORT).show()
                                delay(300)
                                loadFolder(currentPath)
                            } else {
                                Toast.makeText(
                                    this@StorageExplorerActivity,
                                    "Delete failed — permission denied or file in use",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            RecentsAdapter.ActionType.DETAILS -> {
                lifecycleScope.launch {
                    val sizeStr = if (item.isDirectory) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            var count = 0; var bytes = 0L
                            try {
                                File(item.path).walkTopDown().forEach { f ->
                                    if (f.isFile) { count++; bytes += f.length() }
                                }
                            } catch (_: Exception) {}
                            "$count files · ${FileUtils.formatBytes(bytes)}"
                        }
                    } else {
                        FileUtils.formatBytes(item.size)
                    }
                    AlertDialog.Builder(this@StorageExplorerActivity)
                        .setTitle(R.string.action_details)
                        .setMessage(
                            "Name: ${item.name}\n" +
                            "Path: ${item.path}\n" +
                            "Size: $sizeStr\n" +
                            "Modified: ${FileUtils.formatDate(item.dateModified)}"
                        )
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }
}
