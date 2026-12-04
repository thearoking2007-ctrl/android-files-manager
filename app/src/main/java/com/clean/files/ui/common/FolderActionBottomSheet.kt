package com.clean.files.ui.common

import android.app.AlertDialog
import android.media.MediaScannerConnection
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.databinding.BottomSheetFolderActionBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FolderActionBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetFolderActionBinding? = null
    private val binding get() = _binding!!

    private var folderPath: String = ""
    private var folderName: String = ""
    private var onDataChanged: (() -> Unit)? = null

    companion object {
        private const val ARG_FOLDER_PATH = "ARG_FOLDER_PATH"
        private const val ARG_FOLDER_NAME = "ARG_FOLDER_NAME"

        fun newInstance(
            path: String,
            name: String,
            onDataChanged: () -> Unit
        ): FolderActionBottomSheet {
            val sheet = FolderActionBottomSheet()
            sheet.arguments = Bundle().apply {
                putString(ARG_FOLDER_PATH, path)
                putString(ARG_FOLDER_NAME, name)
            }
            sheet.onDataChanged = onDataChanged
            return sheet
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folderPath = arguments?.getString(ARG_FOLDER_PATH) ?: ""
        folderName = arguments?.getString(ARG_FOLDER_NAME) ?: "Folder"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetFolderActionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvFolderTitle.text = folderName
        binding.tvFolderPath.text = folderPath

        binding.actionCutFolder.setOnClickListener {
            val file = File(folderPath)
            val item = com.clean.files.data.model.FileItem(
                id = file.hashCode().toLong(),
                uri = android.net.Uri.fromFile(file),
                name = folderName,
                path = folderPath,
                size = 0L,
                dateModified = file.lastModified() / 1000,
                mimeType = "resource/folder",
                isDirectory = true,
                category = com.clean.files.data.model.FileCategory.OTHER
            )
            com.clean.files.core.utils.FileClipboard.setClipboard(listOf(item), com.clean.files.core.utils.FileClipboard.Mode.CUT)
            Toast.makeText(requireContext(), "Cut folder: $folderName", Toast.LENGTH_SHORT).show()
            dismiss()
        }

        binding.actionCopyFolder.setOnClickListener {
            val file = File(folderPath)
            val item = com.clean.files.data.model.FileItem(
                id = file.hashCode().toLong(),
                uri = android.net.Uri.fromFile(file),
                name = folderName,
                path = folderPath,
                size = 0L,
                dateModified = file.lastModified() / 1000,
                mimeType = "resource/folder",
                isDirectory = true,
                category = com.clean.files.data.model.FileCategory.OTHER
            )
            com.clean.files.core.utils.FileClipboard.setClipboard(listOf(item), com.clean.files.core.utils.FileClipboard.Mode.COPY)
            Toast.makeText(requireContext(), "Copied folder: $folderName", Toast.LENGTH_SHORT).show()
            dismiss()
        }

        binding.actionCompressFolder.setOnClickListener {
            val file = File(folderPath)
            val defaultZipName = "$folderName.zip"
            val input = EditText(requireContext()).apply { setText(defaultZipName) }
            AlertDialog.Builder(requireContext())
                .setTitle("Compress Folder to ZIP")
                .setView(input)
                .setPositiveButton("Compress") { _, _ ->
                    val zipName = input.text.toString().trim().ifEmpty { defaultZipName }
                    val targetZip = File(file.parentFile, if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip")
                    lifecycleScope.launch {
                        Toast.makeText(requireContext(), "Compressing...", Toast.LENGTH_SHORT).show()
                        val success = com.clean.files.core.utils.ArchiveUtils.compressFiles(listOf(file), targetZip)
                        if (success) {
                            Toast.makeText(requireContext(), "Folder compressed to ${targetZip.name}", Toast.LENGTH_SHORT).show()
                            onDataChanged?.invoke()
                            dismiss()
                        } else {
                            Toast.makeText(requireContext(), "Compression failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        binding.actionRenameFolder.setOnClickListener {
            showRenameDialog()
        }

        binding.actionDeleteFolder.setOnClickListener {
            showDeleteDialog()
        }

        binding.actionDetailsFolder.setOnClickListener {
            showDetailsDialog()
        }
    }

    private fun showRenameDialog() {
        val input = EditText(requireContext()).apply {
            setText(folderName)
            setSelection(folderName.length)
        }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_rename)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && newName != folderName) {
                    lifecycleScope.launch {
                        val (success, newPath) = withContext(Dispatchers.IO) {
                            try {
                                val current = File(folderPath)
                                val dest = File(current.parentFile, newName)
                                val renamed = current.renameTo(dest)
                                Pair(renamed, dest.absolutePath)
                            } catch (e: Exception) {
                                e.printStackTrace()
                                Pair(false, "")
                            }
                        }
                        if (success) {
                            // Rescan both old and new paths so MediaStore stays consistent
                            val ctx = context
                            if (ctx != null) {
                                MediaScannerConnection.scanFile(
                                    ctx,
                                    arrayOf(folderPath, newPath),
                                    null,
                                    null
                                )
                            }
                            Toast.makeText(requireContext(), "Folder renamed", Toast.LENGTH_SHORT).show()
                            onDataChanged?.invoke()
                            dismiss()
                        } else {
                            Toast.makeText(requireContext(), "Rename failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDeleteDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_delete)
            .setMessage("Delete folder \"$folderName\" and all its contents permanently?")
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
                    val parentPath = File(folderPath).parent ?: folderPath
                    val success = withContext(Dispatchers.IO) {
                        try {
                            val dir = File(folderPath)
                            // deleteRecursively() handles nested files and subdirectories
                            dir.deleteRecursively()
                        } catch (e: Exception) {
                            e.printStackTrace()
                            false
                        }
                    }
                    if (success) {
                        // Rescan parent so MediaStore removes all stale entries
                        val ctx = context
                        if (ctx != null) {
                            MediaScannerConnection.scanFile(ctx, arrayOf(parentPath), null, null)
                        }
                        Toast.makeText(requireContext(), "Folder deleted", Toast.LENGTH_SHORT).show()
                        onDataChanged?.invoke()
                        dismiss()
                    } else {
                        Toast.makeText(requireContext(), "Delete failed — folder may be read-only or in use", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDetailsDialog() {
        lifecycleScope.launch {
            val (fileCount, totalBytes) = withContext(Dispatchers.IO) {
                var count = 0
                var bytes = 0L
                try {
                    File(folderPath).walkTopDown().forEach { file ->
                        if (file.isFile) {
                            count++
                            bytes += file.length()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                Pair(count, bytes)
            }

            val details = """
                Name: $folderName
                Path: $folderPath
                Items: $fileCount files
                Total Size: ${FileUtils.formatBytes(totalBytes)}
            """.trimIndent()

            AlertDialog.Builder(requireContext())
                .setTitle(R.string.action_details)
                .setMessage(details)
                .setPositiveButton("OK", null)
                .show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
