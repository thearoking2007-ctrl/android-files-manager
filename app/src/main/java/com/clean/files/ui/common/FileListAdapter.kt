package com.clean.files.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.request.CachePolicy
import coil.size.Precision
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.databinding.ItemFileBinding
import com.clean.files.ui.recents.RecentsAdapter

class FileListAdapter(
    private val onFileClick: (FileItem) -> Unit,
    private val onFileAction: (FileItem, RecentsAdapter.ActionType) -> Unit,
    private val onFileLongClick: ((FileItem, Int) -> Unit)? = null,
    private val onSelectionCountChanged: ((Int) -> Unit)? = null
) : ListAdapter<FileItem, FileListAdapter.FileViewHolder>(DiffCallback) {

    var isSelectionMode = false
        private set
    val selectedItemIds = mutableSetOf<Long>()

    fun enterSelectionMode(initialItem: FileItem) {
        isSelectionMode = true
        selectedItemIds.clear()
        selectedItemIds.add(initialItem.id)
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(selectedItemIds.size)
    }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedItemIds.clear()
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(0)
    }

    fun toggleSelection(item: FileItem) {
        if (selectedItemIds.contains(item.id)) {
            selectedItemIds.remove(item.id)
        } else {
            selectedItemIds.add(item.id)
        }
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(selectedItemIds.size)
        if (selectedItemIds.isEmpty()) {
            exitSelectionMode()
        }
    }

    fun selectRange(fromPosition: Int, toPosition: Int, isSelected: Boolean = true) {
        if (!isSelectionMode) {
            isSelectionMode = true
        }
        for (i in fromPosition..toPosition) {
            if (i in 0 until itemCount) {
                val item = getItem(i)
                if (isSelected) {
                    selectedItemIds.add(item.id)
                } else {
                    selectedItemIds.remove(item.id)
                }
            }
        }
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(selectedItemIds.size)
        if (selectedItemIds.isEmpty()) {
            exitSelectionMode()
        }
    }

    fun selectAll(allItems: List<FileItem>) {
        isSelectionMode = true   // Bug fix: ensure checkboxes display
        selectedItemIds.clear()
        for (item in allItems) {
            selectedItemIds.add(item.id)
        }
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(selectedItemIds.size)
    }

    fun getSelectedFiles(rawFiles: List<FileItem>): List<FileItem> {
        return rawFiles.filter { selectedItemIds.contains(it.id) }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<FileItem>() {
            override fun areItemsTheSame(oldItem: FileItem, newItem: FileItem): Boolean =
                oldItem.path == newItem.path

            override fun areContentsTheSame(oldItem: FileItem, newItem: FileItem): Boolean =
                oldItem == newItem
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileViewHolder {
        val binding = ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return FileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FileViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class FileViewHolder(private val binding: ItemFileBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            binding.tvFileName.text = item.name

            if (item.isDirectory) {
                binding.tvFileSize.text = "Folder"
                binding.tvFileDate.text = FileUtils.formatDate(item.dateModified)
                binding.ivFileThumbnail.setImageResource(R.drawable.ic_folder)
            } else {
                binding.tvFileSize.text = FileUtils.formatBytes(item.size)
                binding.tvFileDate.text = FileUtils.formatDate(item.dateModified)
                when (item.category) {
                    FileCategory.IMAGE -> {
                        binding.ivFileThumbnail.load(item.uri) {
                            size(160, 160)
                            precision(Precision.INEXACT)
                            allowHardware(true)
                            crossfade(false)
                            memoryCachePolicy(CachePolicy.ENABLED)
                            diskCachePolicy(CachePolicy.ENABLED)
                            placeholder(R.drawable.ic_photos)
                            error(R.drawable.ic_document)
                        }
                    }
                    FileCategory.VIDEO -> {
                        com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(
                            binding.ivFileThumbnail,
                            item,
                            160,
                            160
                        )
                    }
                    FileCategory.APK -> binding.ivFileThumbnail.setImageResource(R.drawable.ic_apk)
                    FileCategory.AUDIO -> binding.ivFileThumbnail.setImageResource(R.drawable.ic_music)
                    FileCategory.ARCHIVE -> binding.ivFileThumbnail.setImageResource(R.drawable.ic_archive)
                    else -> binding.ivFileThumbnail.setImageResource(R.drawable.ic_document)
                }
            }

            val isSelected = selectedItemIds.contains(item.id)
            if (isSelectionMode) {
                binding.ivFileSelectCheck.visibility = View.VISIBLE
                binding.btnFileMenu.visibility = View.GONE
                if (isSelected) {
                    binding.ivFileSelectCheck.setImageResource(R.drawable.ic_check_circle)
                    binding.cardFileItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.liquid_cyan)
                } else {
                    binding.ivFileSelectCheck.setImageResource(R.drawable.ic_circle_outline)
                    binding.cardFileItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
                }
            } else {
                binding.ivFileSelectCheck.visibility = View.GONE
                binding.btnFileMenu.visibility = View.VISIBLE
                binding.cardFileItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
            }

            binding.cardFileItem.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(item)
                } else {
                    onFileClick(item)
                }
            }

            binding.cardFileItem.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (!isSelectionMode) {
                    enterSelectionMode(item)
                    onFileLongClick?.invoke(item, pos)
                } else {
                    toggleSelection(item)
                    onFileLongClick?.invoke(item, pos)
                }
                true
            }

            binding.btnFileMenu.setOnClickListener { view ->
                showPopupMenu(view, item)
            }
        }

        private fun showPopupMenu(view: View, item: FileItem) {
            val popup = PopupMenu(view.context, view)
            var order = 0
            if (!item.isDirectory) {
                popup.menu.add(0, 1, order++, R.string.action_open)
                popup.menu.add(0, 6, order++, R.string.action_open_with)
            }
            popup.menu.add(0, 7, order++, "✂  Cut")
            popup.menu.add(0, 8, order++, "📋  Copy")
            popup.menu.add(0, 9, order++, "📦  Compress to ZIP")

            val isArchive = com.clean.files.core.utils.ArchiveUtils.isArchiveName(item.name) ||
                    item.category == FileCategory.ARCHIVE
            if (isArchive) {
                popup.menu.add(0, 10, order++, "📂  Extract Archive")
            }

            val isAudio = item.category == FileCategory.AUDIO ||
                    item.name.endsWith(".mp3", ignoreCase = true) ||
                    item.name.endsWith(".wav", ignoreCase = true) ||
                    item.name.endsWith(".ogg", ignoreCase = true) ||
                    item.name.endsWith(".m4a", ignoreCase = true)
            if (isAudio) {
                popup.menu.add(0, 11, order++, "🔔  Set as Ringtone / Sound")
            }

            if (!item.isDirectory) {
                popup.menu.add(0, 2, order++, R.string.action_share)
            }
            popup.menu.add(0, 3, order++, R.string.action_rename)
            popup.menu.add(0, 4, order++, R.string.action_delete)
            popup.menu.add(0, 5, order++, R.string.action_details)

            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> onFileAction(item, RecentsAdapter.ActionType.OPEN)
                    6 -> onFileAction(item, RecentsAdapter.ActionType.OPEN_WITH)
                    7 -> onFileAction(item, RecentsAdapter.ActionType.CUT)
                    8 -> onFileAction(item, RecentsAdapter.ActionType.COPY)
                    9 -> onFileAction(item, RecentsAdapter.ActionType.COMPRESS)
                    10 -> onFileAction(item, RecentsAdapter.ActionType.EXTRACT)
                    11 -> onFileAction(item, RecentsAdapter.ActionType.SET_AS_RINGTONE)
                    2 -> onFileAction(item, RecentsAdapter.ActionType.SHARE)
                    3 -> onFileAction(item, RecentsAdapter.ActionType.RENAME)
                    4 -> onFileAction(item, RecentsAdapter.ActionType.DELETE)
                    5 -> onFileAction(item, RecentsAdapter.ActionType.DETAILS)
                }
                true
            }
            popup.show()
        }
    }
}
