package com.clean.files.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.MediaFolder
import com.clean.files.databinding.ItemMediaFolderBinding
import com.clean.files.databinding.ItemMediaFolderListBinding

class MediaFolderAdapter(
    private val onFolderClick: (MediaFolder) -> Unit,
    private val onFolderLongClick: ((MediaFolder) -> Unit)? = null
) : ListAdapter<MediaFolder, RecyclerView.ViewHolder>(DiffCallback) {

    var isGrid: Boolean = true
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    companion object {
        private const val TYPE_GRID = 0
        private const val TYPE_LIST = 1

        private val DiffCallback = object : DiffUtil.ItemCallback<MediaFolder>() {
            override fun areItemsTheSame(oldItem: MediaFolder, newItem: MediaFolder): Boolean =
                oldItem.path == newItem.path

            override fun areContentsTheSame(oldItem: MediaFolder, newItem: MediaFolder): Boolean =
                oldItem == newItem
        }
    }

    override fun getItemViewType(position: Int): Int = if (isGrid) TYPE_GRID else TYPE_LIST

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_GRID) {
            val binding = ItemMediaFolderBinding.inflate(inflater, parent, false)
            GridViewHolder(binding)
        } else {
            val binding = ItemMediaFolderListBinding.inflate(inflater, parent, false)
            ListViewHolder(binding)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        if (holder is GridViewHolder) holder.bind(item)
        else if (holder is ListViewHolder) holder.bind(item)
    }

    inner class GridViewHolder(private val binding: ItemMediaFolderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MediaFolder) {
            binding.tvFolderName.text = item.name
            binding.tvFolderItemCount.text = "${item.itemCount} ${if (item.isVideo) "videos" else "tracks"}"
            binding.tvFolderSize.text = FileUtils.formatBytes(item.totalSizeBytes)

            if (item.coverUri != null) {
                binding.ivFolderCover.visibility = View.VISIBLE
                if (item.isVideo) {
                    com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(
                        binding.ivFolderCover,
                        item.coverUri,
                        item.path,
                        240,
                        240
                    )
                } else {
                    binding.ivFolderCover.load(item.coverUri) {
                        crossfade(true)
                        placeholder(R.drawable.ic_music)
                    }
                }
            } else {
                binding.ivFolderCover.visibility = View.GONE
                binding.ivFolderIcon.setImageResource(R.drawable.ic_folder)
            }

            binding.root.setOnClickListener { onFolderClick(item) }

            binding.root.setOnLongClickListener {
                onFolderLongClick?.invoke(item)
                true
            }
        }
    }

    inner class ListViewHolder(private val binding: ItemMediaFolderListBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MediaFolder) {
            binding.tvFolderName.text = item.name
            val sizeStr = FileUtils.formatBytes(item.totalSizeBytes)
            val countStr = "${item.itemCount} ${if (item.isVideo) "videos" else "tracks"}"
            binding.tvFolderDetails.text = "$countStr • $sizeStr"

            binding.root.setOnClickListener { onFolderClick(item) }

            binding.root.setOnLongClickListener {
                onFolderLongClick?.invoke(item)
                true
            }
        }
    }
}
