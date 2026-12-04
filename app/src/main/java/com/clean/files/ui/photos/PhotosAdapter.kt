package com.clean.files.ui.photos

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.request.CachePolicy
import coil.size.Precision
import coil.size.Scale
import com.clean.files.R
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.PhotoTimelineItem
import com.clean.files.databinding.ItemPhotoBinding
import com.clean.files.databinding.ItemPhotoDateHeaderBinding

class PhotosAdapter(
    private val onPhotoClick: (FileItem) -> Unit,
    private val onPhotoLongClick: (FileItem, Int) -> Unit,
    private val onSelectionCountChanged: (Int) -> Unit
) : ListAdapter<PhotoTimelineItem, RecyclerView.ViewHolder>(DiffCallback) {

    var isSelectionMode = false
        private set
    val selectedItemIds = mutableSetOf<Long>()

    fun enterSelectionMode(initialItem: FileItem) {
        isSelectionMode = true
        selectedItemIds.clear()
        selectedItemIds.add(initialItem.id)
        notifyDataSetChanged()
        onSelectionCountChanged(selectedItemIds.size)
    }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedItemIds.clear()
        notifyDataSetChanged()
        onSelectionCountChanged(0)
    }

    fun toggleSelection(item: FileItem) {
        if (selectedItemIds.contains(item.id)) {
            selectedItemIds.remove(item.id)
        } else {
            selectedItemIds.add(item.id)
        }
        notifyDataSetChanged()
        onSelectionCountChanged(selectedItemIds.size)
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
                if (item is PhotoTimelineItem.Photo) {
                    if (isSelected) {
                        selectedItemIds.add(item.fileItem.id)
                    } else {
                        selectedItemIds.remove(item.fileItem.id)
                    }
                }
            }
        }
        notifyDataSetChanged()
        onSelectionCountChanged(selectedItemIds.size)
        if (selectedItemIds.isEmpty()) {
            exitSelectionMode()
        }
    }

    fun toggleDateGroup(header: PhotoTimelineItem.DateHeader) {
        if (!isSelectionMode) {
            isSelectionMode = true
        }
        val allSelected = header.itemIds.isNotEmpty() && selectedItemIds.containsAll(header.itemIds)
        if (allSelected) {
            selectedItemIds.removeAll(header.itemIds.toSet())
        } else {
            selectedItemIds.addAll(header.itemIds)
        }
        notifyDataSetChanged()
        onSelectionCountChanged(selectedItemIds.size)
        if (selectedItemIds.isEmpty()) {
            exitSelectionMode()
        }
    }

    fun selectAll(allItems: List<FileItem>) {
        isSelectionMode = true   // Bug fix: ensure selection mode is active so overlays show
        selectedItemIds.clear()
        for (item in allItems) {
            selectedItemIds.add(item.id)
        }
        notifyDataSetChanged()
        onSelectionCountChanged(selectedItemIds.size)
    }

    fun getSelectedFiles(rawPhotos: List<FileItem>): List<FileItem> {
        return rawPhotos.filter { selectedItemIds.contains(it.id) }
    }

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_PHOTO = 1

        private val DiffCallback = object : DiffUtil.ItemCallback<PhotoTimelineItem>() {
            override fun areItemsTheSame(oldItem: PhotoTimelineItem, newItem: PhotoTimelineItem): Boolean {
                return when {
                    oldItem is PhotoTimelineItem.DateHeader && newItem is PhotoTimelineItem.DateHeader ->
                        oldItem.title == newItem.title
                    oldItem is PhotoTimelineItem.Photo && newItem is PhotoTimelineItem.Photo ->
                        oldItem.fileItem.id == newItem.fileItem.id
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: PhotoTimelineItem, newItem: PhotoTimelineItem): Boolean {
                return oldItem == newItem
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is PhotoTimelineItem.DateHeader -> VIEW_TYPE_HEADER
            is PhotoTimelineItem.Photo -> VIEW_TYPE_PHOTO
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            val binding = ItemPhotoDateHeaderBinding.inflate(inflater, parent, false)
            HeaderViewHolder(binding)
        } else {
            val binding = ItemPhotoBinding.inflate(inflater, parent, false)
            PhotoViewHolder(binding)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is PhotoTimelineItem.DateHeader -> (holder as HeaderViewHolder).bind(item)
            is PhotoTimelineItem.Photo -> (holder as PhotoViewHolder).bind(item.fileItem)
        }
    }

    inner class HeaderViewHolder(private val binding: ItemPhotoDateHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: PhotoTimelineItem.DateHeader) {
            binding.tvDateHeaderTitle.text = item.title
            binding.tvDateHeaderCount.text = "• ${item.count} photos"

            if (isSelectionMode) {
                binding.ivDateCheckbox.visibility = android.view.View.VISIBLE
                val allSelected = item.itemIds.isNotEmpty() && selectedItemIds.containsAll(item.itemIds)
                if (allSelected) {
                    binding.ivDateCheckbox.setImageResource(R.drawable.ic_check_circle)
                } else {
                    binding.ivDateCheckbox.setImageResource(R.drawable.ic_circle_outline)
                }
                binding.ivDateCheckbox.setOnClickListener {
                    toggleDateGroup(item)
                }
            } else {
                binding.ivDateCheckbox.visibility = android.view.View.GONE
            }
        }
    }

    inner class PhotoViewHolder(private val binding: ItemPhotoBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            // Ultra-fast hardware thumbnail decoding with explicit 240x240 downsample
            binding.ivPhotoThumbnail.load(item.uri) {
                size(240, 240) // Downsamples huge 48MP/108MP camera photos at native decode
                precision(Precision.INEXACT)
                scale(Scale.FILL)
                allowHardware(true) // Direct GPU memory rendering
                crossfade(false) // Zero transition hitch during fast 60/90/120Hz scrolling
                memoryCachePolicy(CachePolicy.ENABLED)
                diskCachePolicy(CachePolicy.ENABLED)
                placeholder(R.drawable.ic_photos)
                error(R.drawable.ic_photos)
            }

            // Multi-selection UI indicators
            if (isSelectionMode) {
                binding.ivSelectionCheck.visibility = android.view.View.VISIBLE
                if (selectedItemIds.contains(item.id)) {
                    binding.ivSelectionCheck.setImageResource(R.drawable.ic_check_circle)
                    binding.selectionOverlay.visibility = android.view.View.VISIBLE
                } else {
                    binding.ivSelectionCheck.setImageResource(R.drawable.ic_circle_outline)
                    binding.selectionOverlay.visibility = android.view.View.GONE
                }
            } else {
                binding.ivSelectionCheck.visibility = android.view.View.GONE
                binding.selectionOverlay.visibility = android.view.View.GONE
            }

            binding.root.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(item)
                } else {
                    onPhotoClick(item)
                }
            }

            binding.root.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (!isSelectionMode) {
                    enterSelectionMode(item)
                    onPhotoLongClick(item, pos)
                } else {
                    toggleSelection(item)
                    onPhotoLongClick(item, pos)
                }
                true
            }
        }
    }
}
