package com.clean.files.ui.videos

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.VideoTimelineItem
import com.clean.files.databinding.ItemPhotoDateHeaderBinding
import com.clean.files.databinding.ItemVideoBinding
import com.clean.files.databinding.ItemVideoCompactBinding
import com.clean.files.ui.recents.RecentsAdapter

class VideosAdapter(
    private val onVideoClick: (FileItem) -> Unit,
    private val onVideoAction: (FileItem, RecentsAdapter.ActionType) -> Unit,
    private val onVideoLongClick: ((FileItem, Int) -> Unit)? = null,
    private val onSelectionCountChanged: ((Int) -> Unit)? = null
) : ListAdapter<VideoTimelineItem, RecyclerView.ViewHolder>(DiffCallback) {

    var isCompactGrid: Boolean = true
        set(value) {
            field = value
            notifyDataSetChanged()
        }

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
                if (item is VideoTimelineItem.Video) {
                    if (isSelected) {
                        selectedItemIds.add(item.fileItem.id)
                    } else {
                        selectedItemIds.remove(item.fileItem.id)
                    }
                }
            }
        }
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(selectedItemIds.size)
        if (selectedItemIds.isEmpty()) {
            exitSelectionMode()
        }
    }

    fun toggleDateGroup(header: VideoTimelineItem.DateHeader) {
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

    fun getSelectedFiles(rawVideos: List<FileItem>): List<FileItem> {
        return rawVideos.filter { selectedItemIds.contains(it.id) }
    }

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_COMPACT = 1
        const val VIEW_TYPE_DETAILED = 2

        private val DiffCallback = object : DiffUtil.ItemCallback<VideoTimelineItem>() {
            override fun areItemsTheSame(oldItem: VideoTimelineItem, newItem: VideoTimelineItem): Boolean {
                return when {
                    oldItem is VideoTimelineItem.DateHeader && newItem is VideoTimelineItem.DateHeader ->
                        oldItem.title == newItem.title
                    oldItem is VideoTimelineItem.Video && newItem is VideoTimelineItem.Video ->
                        oldItem.fileItem.id == newItem.fileItem.id
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: VideoTimelineItem, newItem: VideoTimelineItem): Boolean {
                return oldItem == newItem
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is VideoTimelineItem.DateHeader -> VIEW_TYPE_HEADER
            is VideoTimelineItem.Video -> if (isCompactGrid) VIEW_TYPE_COMPACT else VIEW_TYPE_DETAILED
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> {
                val binding = ItemPhotoDateHeaderBinding.inflate(inflater, parent, false)
                HeaderViewHolder(binding)
            }
            VIEW_TYPE_COMPACT -> {
                val binding = ItemVideoCompactBinding.inflate(inflater, parent, false)
                CompactViewHolder(binding)
            }
            else -> {
                val binding = ItemVideoBinding.inflate(inflater, parent, false)
                DetailedViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is VideoTimelineItem.DateHeader -> (holder as HeaderViewHolder).bind(item)
            is VideoTimelineItem.Video -> {
                if (holder is CompactViewHolder) holder.bind(item.fileItem)
                else if (holder is DetailedViewHolder) holder.bind(item.fileItem)
            }
        }
    }

    inner class HeaderViewHolder(private val binding: ItemPhotoDateHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: VideoTimelineItem.DateHeader) {
            binding.tvDateHeaderTitle.text = item.title
            binding.tvDateHeaderCount.text = "• ${item.count} videos"

            if (isSelectionMode) {
                binding.ivDateCheckbox.visibility = View.VISIBLE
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
                binding.ivDateCheckbox.visibility = View.GONE
            }
        }
    }

    inner class CompactViewHolder(private val binding: ItemVideoCompactBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            binding.tvVideoName.text = item.name
            binding.tvVideoDuration.text = FileUtils.formatDuration(item.durationMs)

            com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(binding.ivVideoThumbnail, item, 240, 240)

            val isSelected = selectedItemIds.contains(item.id)
            if (isSelectionMode) {
                binding.ivSelectionCheck.visibility = View.VISIBLE
                if (isSelected) {
                    binding.ivSelectionCheck.setImageResource(R.drawable.ic_check_circle)
                    binding.cardVideoCompact.strokeColor = ContextCompat.getColor(binding.root.context, R.color.liquid_cyan)
                } else {
                    binding.ivSelectionCheck.setImageResource(R.drawable.ic_circle_outline)
                    binding.cardVideoCompact.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
                }
            } else {
                binding.ivSelectionCheck.visibility = View.GONE
                binding.cardVideoCompact.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
            }

            binding.cardVideoCompact.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(item)
                } else {
                    onVideoClick(item)
                }
            }

            binding.cardVideoCompact.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (!isSelectionMode) {
                    enterSelectionMode(item)
                    onVideoLongClick?.invoke(item, pos)
                } else {
                    toggleSelection(item)
                    onVideoLongClick?.invoke(item, pos)
                }
                true
            }

            binding.btnVideoMenu.setOnClickListener { view ->
                showPopupMenu(view, item)
            }
        }

        private fun showPopupMenu(view: View, item: FileItem) {
            val popup = PopupMenu(view.context, view)
            popup.menu.add(0, 1, 0, R.string.action_open)
            popup.menu.add(0, 6, 1, R.string.action_open_with)
            popup.menu.add(0, 2, 2, R.string.action_share)
            popup.menu.add(0, 3, 3, R.string.action_rename)
            popup.menu.add(0, 4, 4, R.string.action_delete)
            popup.menu.add(0, 5, 5, R.string.action_details)

            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> onVideoAction(item, RecentsAdapter.ActionType.OPEN)
                    6 -> onVideoAction(item, RecentsAdapter.ActionType.OPEN_WITH)
                    2 -> onVideoAction(item, RecentsAdapter.ActionType.SHARE)
                    3 -> onVideoAction(item, RecentsAdapter.ActionType.RENAME)
                    4 -> onVideoAction(item, RecentsAdapter.ActionType.DELETE)
                    5 -> onVideoAction(item, RecentsAdapter.ActionType.DETAILS)
                }
                true
            }
            popup.show()
        }
    }

    inner class DetailedViewHolder(private val binding: ItemVideoBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            binding.tvVideoName.text = item.name
            binding.tvVideoSize.text = FileUtils.formatBytes(item.size)
            binding.tvVideoDuration.text = FileUtils.formatDuration(item.durationMs)

            com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(binding.ivVideoThumbnail, item, 320, 240)

            val isSelected = selectedItemIds.contains(item.id)
            if (isSelectionMode) {
                binding.ivSelectionCheck.visibility = View.VISIBLE
                if (isSelected) {
                    binding.ivSelectionCheck.setImageResource(R.drawable.ic_check_circle)
                    binding.cardVideoItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.liquid_cyan)
                } else {
                    binding.ivSelectionCheck.setImageResource(R.drawable.ic_circle_outline)
                    binding.cardVideoItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
                }
            } else {
                binding.ivSelectionCheck.visibility = View.GONE
                binding.cardVideoItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
            }

            binding.cardVideoItem.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(item)
                } else {
                    onVideoClick(item)
                }
            }

            binding.cardVideoItem.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (!isSelectionMode) {
                    enterSelectionMode(item)
                    onVideoLongClick?.invoke(item, pos)
                } else {
                    toggleSelection(item)
                    onVideoLongClick?.invoke(item, pos)
                }
                true
            }

            binding.btnVideoMenu.setOnClickListener { view ->
                showPopupMenu(view, item)
            }
        }

        private fun showPopupMenu(view: View, item: FileItem) {
            val popup = PopupMenu(view.context, view)
            popup.menu.add(0, 1, 0, R.string.action_open)
            popup.menu.add(0, 6, 1, R.string.action_open_with)
            popup.menu.add(0, 2, 2, R.string.action_share)
            popup.menu.add(0, 3, 3, R.string.action_rename)
            popup.menu.add(0, 4, 4, R.string.action_delete)
            popup.menu.add(0, 5, 5, R.string.action_details)

            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> onVideoAction(item, RecentsAdapter.ActionType.OPEN)
                    6 -> onVideoAction(item, RecentsAdapter.ActionType.OPEN_WITH)
                    2 -> onVideoAction(item, RecentsAdapter.ActionType.SHARE)
                    3 -> onVideoAction(item, RecentsAdapter.ActionType.RENAME)
                    4 -> onVideoAction(item, RecentsAdapter.ActionType.DELETE)
                    5 -> onVideoAction(item, RecentsAdapter.ActionType.DETAILS)
                }
                true
            }
            popup.show()
        }
    }
}
