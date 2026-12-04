package com.clean.files.ui.music

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.model.MusicTimelineItem
import com.clean.files.databinding.ItemMusicBinding
import com.clean.files.databinding.ItemMusicCardBinding
import com.clean.files.databinding.ItemPhotoDateHeaderBinding
import com.clean.files.ui.recents.RecentsAdapter

class MusicAdapter(
    private val onMusicClick: (FileItem) -> Unit,
    private val onMusicAction: (FileItem, RecentsAdapter.ActionType) -> Unit,
    private val onMusicLongClick: ((FileItem, Int) -> Unit)? = null,
    private val onSelectionCountChanged: ((Int) -> Unit)? = null,
    var onPlaySection: ((List<FileItem>) -> Unit)? = null
) : ListAdapter<MusicTimelineItem, RecyclerView.ViewHolder>(DiffCallback) {

    var isBoxView = false
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var isCardViewMode: Boolean
        get() = isBoxView
        set(value) {
            isBoxView = value
        }

    fun submitMusicList(tracks: List<FileItem>, commitCallback: Runnable? = null) {
        val items = tracks.map { MusicTimelineItem.Track(it) }
        submitList(items, commitCallback)
    }

    fun submitHomeSections(sections: List<com.clean.files.data.online.echomusic.EchoSection>, commitCallback: Runnable? = null) {
        val items = mutableListOf<MusicTimelineItem>()
        for (sec in sections) {
            if (sec.items.isEmpty()) continue
            items.add(
                MusicTimelineItem.SectionHeader(
                    title = sec.title,
                    subtitle = sec.subtitle,
                    count = sec.items.size,
                    sectionItems = sec.items
                )
            )
            for (track in sec.items) {
                items.add(MusicTimelineItem.Track(track, sec.title))
            }
        }
        submitList(items, commitCallback)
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
                if (item is MusicTimelineItem.Track) {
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

    fun toggleDateGroup(header: MusicTimelineItem.DateHeader) {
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
        isSelectionMode = true
        selectedItemIds.clear()
        for (item in allItems) {
            selectedItemIds.add(item.id)
        }
        notifyDataSetChanged()
        onSelectionCountChanged?.invoke(selectedItemIds.size)
    }

    fun getSelectedFiles(rawMusic: List<FileItem>): List<FileItem> {
        return rawMusic.filter { selectedItemIds.contains(it.id) }
    }

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_TRACK_ROW = 1
        const val VIEW_TYPE_TRACK_CARD = 2
        const val VIEW_TYPE_SECTION_HEADER = 3

        private val DiffCallback = object : DiffUtil.ItemCallback<MusicTimelineItem>() {
            override fun areItemsTheSame(oldItem: MusicTimelineItem, newItem: MusicTimelineItem): Boolean {
                return when {
                    oldItem is MusicTimelineItem.DateHeader && newItem is MusicTimelineItem.DateHeader ->
                        oldItem.title == newItem.title
                    oldItem is MusicTimelineItem.SectionHeader && newItem is MusicTimelineItem.SectionHeader ->
                        oldItem.title == newItem.title
                    oldItem is MusicTimelineItem.Track && newItem is MusicTimelineItem.Track ->
                        oldItem.fileItem.id == newItem.fileItem.id
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: MusicTimelineItem, newItem: MusicTimelineItem): Boolean {
                return oldItem == newItem
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is MusicTimelineItem.DateHeader -> VIEW_TYPE_HEADER
            is MusicTimelineItem.SectionHeader -> VIEW_TYPE_SECTION_HEADER
            is MusicTimelineItem.Track -> if (isBoxView) VIEW_TYPE_TRACK_CARD else VIEW_TYPE_TRACK_ROW
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> {
                val binding = ItemPhotoDateHeaderBinding.inflate(inflater, parent, false)
                HeaderViewHolder(binding)
            }
            VIEW_TYPE_SECTION_HEADER -> {
                val binding = com.clean.files.databinding.ItemMusicSectionHeaderBinding.inflate(inflater, parent, false)
                SectionHeaderViewHolder(binding)
            }
            VIEW_TYPE_TRACK_CARD -> {
                val binding = ItemMusicCardBinding.inflate(inflater, parent, false)
                CardViewHolder(binding)
            }
            else -> {
                val binding = ItemMusicBinding.inflate(inflater, parent, false)
                MusicViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is MusicTimelineItem.DateHeader -> (holder as HeaderViewHolder).bind(item)
            is MusicTimelineItem.SectionHeader -> (holder as SectionHeaderViewHolder).bind(item)
            is MusicTimelineItem.Track -> {
                if (holder is CardViewHolder) {
                    holder.bind(item.fileItem)
                } else if (holder is MusicViewHolder) {
                    holder.bind(item.fileItem)
                }
            }
        }
    }

    inner class SectionHeaderViewHolder(private val binding: com.clean.files.databinding.ItemMusicSectionHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(header: MusicTimelineItem.SectionHeader) {
            binding.tvSectionTitle.text = header.title
            if (!header.subtitle.isNullOrBlank()) {
                binding.tvSectionSubtitle.text = header.subtitle
                binding.tvSectionSubtitle.visibility = View.VISIBLE
            } else {
                binding.tvSectionSubtitle.visibility = View.GONE
            }

            if (header.sectionItems.isNotEmpty() && onPlaySection != null) {
                binding.btnSectionPlayAll.visibility = View.VISIBLE
                binding.btnSectionPlayAll.setOnClickListener {
                    onPlaySection?.invoke(header.sectionItems)
                }
            } else {
                binding.btnSectionPlayAll.visibility = View.GONE
            }
        }
    }

    inner class HeaderViewHolder(private val binding: ItemPhotoDateHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MusicTimelineItem.DateHeader) {
            binding.tvDateHeaderTitle.text = item.title
            binding.tvDateHeaderCount.text = "• ${item.count} tracks"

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

    inner class MusicViewHolder(private val binding: ItemMusicBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            binding.tvMusicTitle.text = item.name
            val attribution = com.clean.files.data.online.providers.MusicProvider.getAttribution(item)
            val availability = com.clean.files.data.online.providers.MusicProvider.getPlaybackAvailability(item)
            val artistText = item.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            val albumOrMovie = item.album?.takeIf { it.isNotBlank() && !it.equals(item.name, true) && !it.contains("youtube", true) }
            val durationText = FileUtils.formatDuration(item.durationMs)
            val detailLine = if (albumOrMovie != null) {
                "$attribution $availability • $artistText • 🎬 $albumOrMovie • $durationText"
            } else {
                "$attribution $availability • $artistText • $durationText"
            }
            binding.tvMusicArtistDuration.text = detailLine

            // Clear previous artwork immediately to prevent stale flicker during RecyclerView reuse
            binding.ivMusicAlbumArt.setImageResource(R.drawable.ic_music)

            when {
                !item.albumArtUrl.isNullOrEmpty() -> {
                    // Online track with artwork URL
                    binding.ivMusicAlbumArt.load(item.albumArtUrl) {
                        size(120, 120)
                        allowHardware(true)
                        placeholder(R.drawable.ic_music)
                        error(R.drawable.ic_music)
                    }
                }
                item.category == FileCategory.VIDEO -> {
                    com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(
                        binding.ivMusicAlbumArt,
                        item,
                        120,
                        120
                    )
                }
                item.album != null -> {
                    // Local music track — load album art via MediaStore album art URI
                    val albumArtUri = android.net.Uri.parse(
                        "content://media/external/audio/albumart/${item.id}"
                    )
                    binding.ivMusicAlbumArt.load(albumArtUri) {
                        size(120, 120)
                        allowHardware(true)
                        placeholder(R.drawable.ic_music)
                        error(R.drawable.ic_music)
                    }
                }
                else -> binding.ivMusicAlbumArt.setImageResource(R.drawable.ic_music)
            }

            val isSelected = selectedItemIds.contains(item.id)
            if (isSelectionMode) {
                binding.ivMusicSelectCheck.visibility = View.VISIBLE
                if (isSelected) {
                    binding.ivMusicSelectCheck.setImageResource(R.drawable.ic_check_circle)
                    binding.cardMusicItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.liquid_cyan)
                } else {
                    binding.ivMusicSelectCheck.setImageResource(R.drawable.ic_circle_outline)
                    binding.cardMusicItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
                }
            } else {
                binding.ivMusicSelectCheck.visibility = View.GONE
                binding.cardMusicItem.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
            }

            binding.cardMusicItem.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(item)
                } else {
                    onMusicClick(item)
                }
            }

            binding.cardMusicItem.setOnLongClickListener {
                if (isSelectionMode) {
                    val pos = bindingAdapterPosition
                    toggleSelection(item)
                    onMusicLongClick?.invoke(item, pos)
                } else {
                    SongOptionsHelper.showSongOptions(binding.root.context, item) {
                        onMusicClick(it)
                    }
                }
                true
            }

            binding.btnMusicMenu.setOnClickListener { view ->
                SongOptionsHelper.showSongOptions(view.context, item) {
                    onMusicClick(it)
                }
            }
        }
    }

    inner class CardViewHolder(private val binding: ItemMusicCardBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FileItem) {
            binding.tvCardMusicTitle.text = item.name
            val attribution = com.clean.files.data.online.providers.MusicProvider.getAttribution(item)
            val availability = com.clean.files.data.online.providers.MusicProvider.getPlaybackAvailability(item)
            val artistText = item.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            binding.tvCardMusicArtist.text = "$attribution $availability • $artistText"

            // Clear previous artwork immediately to prevent stale flicker during RecyclerView reuse
            binding.ivCardAlbumArt.setImageResource(R.drawable.ic_music)

            when {
                !item.albumArtUrl.isNullOrEmpty() -> {
                    binding.ivCardAlbumArt.load(item.albumArtUrl) {
                        size(280, 280)
                        allowHardware(true)
                        placeholder(R.drawable.ic_music)
                        error(R.drawable.ic_music)
                    }
                }
                item.category == FileCategory.VIDEO -> {
                    com.clean.files.core.utils.VideoThumbnailHelper.loadPreview(
                        binding.ivCardAlbumArt,
                        item,
                        200,
                        200
                    )
                }
                item.album != null -> {
                    // Local music track — load album art via MediaStore album art URI
                    val albumArtUri = android.net.Uri.parse(
                        "content://media/external/audio/albumart/${item.id}"
                    )
                    binding.ivCardAlbumArt.load(albumArtUri) {
                        size(280, 280)
                        allowHardware(true)
                        placeholder(R.drawable.ic_music)
                        error(R.drawable.ic_music)
                    }
                }
                else -> binding.ivCardAlbumArt.setImageResource(R.drawable.ic_music)
            }

            val isSelected = selectedItemIds.contains(item.id)
            if (isSelectionMode) {
                binding.ivCardSelectCheck.visibility = View.VISIBLE
                if (isSelected) {
                    binding.ivCardSelectCheck.setImageResource(R.drawable.ic_check_circle)
                    binding.cardMusicCard.strokeColor = ContextCompat.getColor(binding.root.context, R.color.liquid_cyan)
                } else {
                    binding.ivCardSelectCheck.setImageResource(R.drawable.ic_circle_outline)
                    binding.cardMusicCard.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
                }
            } else {
                binding.ivCardSelectCheck.visibility = View.GONE
                binding.cardMusicCard.strokeColor = ContextCompat.getColor(binding.root.context, R.color.border_subtle)
            }

            binding.cardMusicCard.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(item)
                } else {
                    onMusicClick(item)
                }
            }

            binding.cardMusicCard.setOnLongClickListener {
                if (isSelectionMode) {
                    val pos = bindingAdapterPosition
                    toggleSelection(item)
                    onMusicLongClick?.invoke(item, pos)
                } else {
                    SongOptionsHelper.showSongOptions(binding.root.context, item) {
                        onMusicClick(it)
                    }
                }
                true
            }

            binding.btnCardMusicMenu.setOnClickListener { view ->
                SongOptionsHelper.showSongOptions(view.context, item) {
                    onMusicClick(it)
                }
            }
        }
    }
}
