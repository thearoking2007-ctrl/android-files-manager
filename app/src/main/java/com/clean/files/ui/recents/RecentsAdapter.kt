package com.clean.files.ui.recents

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
import com.clean.files.data.model.SortOption
import com.clean.files.data.model.StorageDrive
import com.clean.files.databinding.ItemFileBinding
import com.clean.files.databinding.ItemRecentsHeaderBinding

class RecentsAdapter(
    private val onStorageDriveClick: (StorageDrive) -> Unit,
    private val onCategoryClick: (FileCategory) -> Unit,
    private val onSortClick: (SortOption) -> Unit,
    private val onFileClick: (FileItem) -> Unit,
    private val onFileAction: (FileItem, ActionType) -> Unit,
    private val onFileLongClick: ((FileItem, Int) -> Unit)? = null,
    private val onSelectionCountChanged: ((Int) -> Unit)? = null
) : ListAdapter<FileItem, RecyclerView.ViewHolder>(DiffCallback) {

    enum class ActionType {
        OPEN, OPEN_WITH, CUT, COPY, COMPRESS, EXTRACT, SET_AS_RINGTONE, RENAME, DELETE, SHARE, DETAILS
    }

    var isSelectionMode = false
        private set
    val selectedItemIds = mutableSetOf<Long>()

    private var storageDrives: List<StorageDrive> = emptyList()
    private var currentSort: SortOption = SortOption.DATE_DESC

    fun updateStorageDrives(drives: List<StorageDrive>) {
        this.storageDrives = drives
        notifyItemChanged(0)
    }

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
            val fileIndex = i - 1
            if (fileIndex in 0 until super.getItemCount()) {
                val item = getItem(fileIndex)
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
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_ITEM = 1

        private val DiffCallback = object : DiffUtil.ItemCallback<FileItem>() {
            override fun areItemsTheSame(oldItem: FileItem, newItem: FileItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: FileItem, newItem: FileItem): Boolean =
                oldItem == newItem
        }
    }

    override fun getItemViewType(position: Int): Int {
        return if (position == 0) VIEW_TYPE_HEADER else VIEW_TYPE_ITEM
    }

    override fun getItemCount(): Int {
        return super.getItemCount() + 1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            val binding = ItemRecentsHeaderBinding.inflate(inflater, parent, false)
            HeaderViewHolder(binding)
        } else {
            val binding = ItemFileBinding.inflate(inflater, parent, false)
            FileViewHolder(binding)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is HeaderViewHolder) {
            holder.bind()
        } else if (holder is FileViewHolder) {
            val item = getItem(position - 1)
            holder.bind(item)
        }
    }

    inner class HeaderViewHolder(private val binding: ItemRecentsHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind() {
            // 1. Storage Drives (This PC / Computer Drives)
            val internalDrive = storageDrives.find { !it.isRemovable }
            if (internalDrive != null) {
                val freeStr = FileUtils.formatBytes(internalDrive.freeBytes)
                val totalStr = FileUtils.formatBytes(internalDrive.totalBytes)
                binding.tvInternalStorageSubtitle.text = "$freeStr free of $totalStr"
                binding.tvInternalStoragePercent.text = "${internalDrive.usedPercent}% used"
                binding.pbInternalStorage.progress = internalDrive.usedPercent
                binding.cardStorageInternal.setOnClickListener { onStorageDriveClick(internalDrive) }
            }

            val sdDrive = storageDrives.find { it.isRemovable }
            if (sdDrive != null && sdDrive.isAvailable) {
                binding.cardStorageSd.visibility = View.VISIBLE
                val freeStr = FileUtils.formatBytes(sdDrive.freeBytes)
                val totalStr = FileUtils.formatBytes(sdDrive.totalBytes)
                binding.tvSdStorageSubtitle.text = "$freeStr free of $totalStr"
                binding.tvSdStoragePercent.text = "${sdDrive.usedPercent}% used"
                binding.pbSdStorage.progress = sdDrive.usedPercent
                binding.cardStorageSd.setOnClickListener { onStorageDriveClick(sdDrive) }
            } else {
                binding.cardStorageSd.visibility = View.GONE
            }

            // 2. Category Boxes
            binding.cardCategoryApks.setOnClickListener { onCategoryClick(FileCategory.APK) }
            binding.cardCategoryDocs.setOnClickListener { onCategoryClick(FileCategory.DOCUMENT) }
            binding.cardCategoryDownloads.setOnClickListener { onCategoryClick(FileCategory.DOWNLOAD) }
            binding.cardCategoryArchives.setOnClickListener { onCategoryClick(FileCategory.ARCHIVE) }

            // 3. Quick Sort Chips
            binding.chipSortDate.setOnClickListener {
                currentSort = if (currentSort == SortOption.DATE_DESC) SortOption.DATE_ASC else SortOption.DATE_DESC
                binding.chipSortDate.text = if (currentSort == SortOption.DATE_DESC) "Date ↓" else "Date ↑"
                onSortClick(currentSort)
            }

            binding.chipSortName.setOnClickListener {
                currentSort = if (currentSort == SortOption.NAME_ASC) SortOption.NAME_DESC else SortOption.NAME_ASC
                binding.chipSortName.text = if (currentSort == SortOption.NAME_ASC) "Name A-Z" else "Name Z-A"
                onSortClick(currentSort)
            }

            binding.chipSortSize.setOnClickListener {
                currentSort = if (currentSort == SortOption.SIZE_DESC) SortOption.SIZE_ASC else SortOption.SIZE_DESC
                binding.chipSortSize.text = if (currentSort == SortOption.SIZE_DESC) "Size ↓" else "Size ↑"
                onSortClick(currentSort)
            }
        }
    }

    inner class FileViewHolder(private val binding: ItemFileBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            binding.tvFileName.text = item.name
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
            popup.menu.add(0, 1, order++, R.string.action_open)
            popup.menu.add(0, 6, order++, R.string.action_open_with)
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

            popup.menu.add(0, 2, order++, R.string.action_share)
            popup.menu.add(0, 3, order++, R.string.action_rename)
            popup.menu.add(0, 4, order++, R.string.action_delete)
            popup.menu.add(0, 5, order++, R.string.action_details)

            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> onFileAction(item, ActionType.OPEN)
                    6 -> onFileAction(item, ActionType.OPEN_WITH)
                    7 -> onFileAction(item, ActionType.CUT)
                    8 -> onFileAction(item, ActionType.COPY)
                    9 -> onFileAction(item, ActionType.COMPRESS)
                    10 -> onFileAction(item, ActionType.EXTRACT)
                    11 -> onFileAction(item, ActionType.SET_AS_RINGTONE)
                    2 -> onFileAction(item, ActionType.SHARE)
                    3 -> onFileAction(item, ActionType.RENAME)
                    4 -> onFileAction(item, ActionType.DELETE)
                    5 -> onFileAction(item, ActionType.DETAILS)
                }
                true
            }
            popup.show()
        }
    }
}
