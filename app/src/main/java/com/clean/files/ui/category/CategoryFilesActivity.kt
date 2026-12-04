package com.clean.files.ui.category

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.SortOption
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.ActivityCategoryFilesBinding
import com.clean.files.ui.common.FileListAdapter
import com.clean.files.ui.recents.RecentsAdapter
import kotlinx.coroutines.launch

class CategoryFilesActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CATEGORY = "EXTRA_CATEGORY"
    }

    private lateinit var binding: ActivityCategoryFilesBinding
    private lateinit var repository: FileRepository
    private lateinit var adapter: FileListAdapter

    private var rawFiles = listOf<FileItem>()
    private var currentSort = SortOption.DATE_DESC

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCategoryFilesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = FileRepository(this)

        val categoryName = intent.getStringExtra(EXTRA_CATEGORY) ?: FileCategory.DOCUMENT.name
        val category = try {
            FileCategory.valueOf(categoryName)
        } catch (e: Exception) {
            FileCategory.DOCUMENT
        }

        binding.toolbarCategory.title = when (category) {
            FileCategory.APK -> "APKs & Installers"
            FileCategory.DOCUMENT -> "Documents & PDFs"
            FileCategory.DOWNLOAD -> "Downloads"
            FileCategory.ARCHIVE -> "Archives & ZIPs"
            else -> "Files"
        }
        binding.toolbarCategory.setNavigationOnClickListener { finish() }

        setupRecyclerView()
        setupSortChips()
        loadFiles(category)
    }

    private fun setupRecyclerView() {
        lateinit var dragSelectTouchListener: com.clean.files.core.utils.DragSelectTouchListener

        adapter = FileListAdapter(
            onFileClick = { fileItem ->
                FileUtils.openFile(this, fileItem)
            },
            onFileAction = { fileItem, action ->
                handleFileAction(fileItem, action)
            },
            onFileLongClick = { _, pos ->
                dragSelectTouchListener.startDragSelection(pos)
            }
        )

        binding.recyclerCategoryFiles.layoutManager = LinearLayoutManager(this)
        binding.recyclerCategoryFiles.adapter = adapter

        dragSelectTouchListener = com.clean.files.core.utils.DragSelectTouchListener(
            onSelectRange = { from, to, selected ->
                adapter.selectRange(from, to, selected)
            }
        )
        dragSelectTouchListener.attachToRecyclerView(binding.recyclerCategoryFiles)
    }

    private fun setupSortChips() {
        binding.chipCatDate.setOnClickListener {
            currentSort = if (currentSort == SortOption.DATE_DESC) SortOption.DATE_ASC else SortOption.DATE_DESC
            binding.chipCatDate.text = if (currentSort == SortOption.DATE_DESC) "Date ↓" else "Date ↑"
            applySort()
        }

        binding.chipCatName.setOnClickListener {
            currentSort = if (currentSort == SortOption.NAME_ASC) SortOption.NAME_DESC else SortOption.NAME_ASC
            binding.chipCatName.text = if (currentSort == SortOption.NAME_ASC) "A–Z" else "Z–A"
            applySort()
        }

        binding.chipCatSize.setOnClickListener {
            currentSort = if (currentSort == SortOption.SIZE_DESC) SortOption.SIZE_ASC else SortOption.SIZE_DESC
            binding.chipCatSize.text = if (currentSort == SortOption.SIZE_DESC) "Size ↓" else "Size ↑"
            applySort()
        }
    }

    private fun loadFiles(category: FileCategory) {
        lifecycleScope.launch {
            rawFiles = repository.getCategoryFiles(category)
            binding.tvCategoryFileCount.text = "${rawFiles.size} items"
            applySort()
            binding.tvEmptyCategory.visibility = if (rawFiles.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun applySort() {
        val sorted = repository.sortFiles(rawFiles, currentSort)
        adapter.submitList(sorted)
    }

    private fun handleFileAction(item: FileItem, action: RecentsAdapter.ActionType) {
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
                            Toast.makeText(this@CategoryFilesActivity, "Compressing...", Toast.LENGTH_SHORT).show()
                            val success = repository.compressFiles(listOf(item), targetZip)
                            if (success) {
                                Toast.makeText(this@CategoryFilesActivity, "Compressed to ${targetZip.name}", Toast.LENGTH_SHORT).show()
                                val cat = try {
                                    FileCategory.valueOf(intent.getStringExtra(EXTRA_CATEGORY) ?: "")
                                } catch (e: Exception) { FileCategory.DOCUMENT }
                                loadFiles(cat)
                            } else {
                                Toast.makeText(this@CategoryFilesActivity, "Compression failed", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(this@CategoryFilesActivity, "Extracting...", Toast.LENGTH_SHORT).show()
                    val success = repository.extractArchive(item, destDir)
                    if (success) {
                        Toast.makeText(this@CategoryFilesActivity, "Extracted to ${destDir.name}", Toast.LENGTH_SHORT).show()
                        val cat = try {
                            FileCategory.valueOf(intent.getStringExtra(EXTRA_CATEGORY) ?: "")
                        } catch (e: Exception) { FileCategory.DOCUMENT }
                        loadFiles(cat)
                    } else {
                        Toast.makeText(this@CategoryFilesActivity, "Extraction failed", Toast.LENGTH_SHORT).show()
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
                                    Toast.makeText(this@CategoryFilesActivity, "Renamed", Toast.LENGTH_SHORT).show()
                                    val cat = try {
                                        FileCategory.valueOf(intent.getStringExtra(EXTRA_CATEGORY) ?: "")
                                    } catch (e: Exception) { FileCategory.DOCUMENT }
                                    loadFiles(cat)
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
                                Toast.makeText(this@CategoryFilesActivity, "Deleted", Toast.LENGTH_SHORT).show()
                                val cat = try {
                                    FileCategory.valueOf(intent.getStringExtra(EXTRA_CATEGORY) ?: "")
                                } catch (e: Exception) { FileCategory.DOCUMENT }
                                loadFiles(cat)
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
