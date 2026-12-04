package com.clean.files.ui.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.clean.files.databinding.BottomSheetMusicQueueBinding
import com.clean.files.databinding.ItemMusicBinding
import com.clean.files.ui.music.SongOptionsHelper
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MusicQueueBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetMusicQueueBinding? = null
    private val binding get() = _binding!!

    private var queueItems = mutableListOf<FileItem>()
    private var onTrackSelected: ((FileItem) -> Unit)? = null
    private var onQueueModified: ((List<FileItem>) -> Unit)? = null
    private lateinit var queueAdapter: QueueAdapter

    companion object {
        fun newInstance(
            queue: List<FileItem>,
            onTrackSelected: (FileItem) -> Unit,
            onQueueModified: (List<FileItem>) -> Unit
        ): MusicQueueBottomSheet {
            val sheet = MusicQueueBottomSheet()
            sheet.queueItems = queue.toMutableList()
            sheet.onTrackSelected = onTrackSelected
            sheet.onQueueModified = onQueueModified
            return sheet
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetMusicQueueBinding.inflate(inflater, container, false)
        return binding.root
    }

    private val queuePlaybackListener = object : MusicPlayerManager.PlaybackListener {
        override fun onTrackChanged(track: FileItem?) {}
        override fun onIsPlayingChanged(isPlaying: Boolean) {}
        override fun onQueueChanged(queue: List<FileItem>, currentIndex: Int) {
            queueItems = synchronized(MusicPlayerManager.musicQueue) {
                MusicPlayerManager.musicQueue.toMutableList()
            }
            _binding?.tvQueueCount?.text = "(${queueItems.size} tracks)"
            queueAdapter.notifyDataSetChanged()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvQueueCount.text = "(${queueItems.size} tracks)"
        binding.btnQueueClose.setOnClickListener { dismiss() }

        binding.btnClearQueue.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear Queue")
                .setMessage("Do you want to clear upcoming songs from the queue?")
                .setPositiveButton("Clear") { _, _ ->
                    MusicPlayerManager.clearUpcomingQueue(requireContext())
                    queueItems = synchronized(MusicPlayerManager.musicQueue) {
                        MusicPlayerManager.musicQueue.toMutableList()
                    }
                    binding.tvQueueCount.text = "(${queueItems.size} tracks)"
                    queueAdapter.notifyDataSetChanged()
                    onQueueModified?.invoke(queueItems)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.btnQueueStartRadio.setOnClickListener {
            val cur = MusicPlayerManager.currentPlayingTrack
            if (cur != null) {
                MusicPlayerManager.autoQueueSimilarVibe(requireContext(), cur, forceRefresh = true)
                android.widget.Toast.makeText(requireContext(), "📻 Starting Echo Music Radio for ${cur.name}...", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(requireContext(), "No song currently playing", android.widget.Toast.LENGTH_SHORT).show()
            }
        }

        queueAdapter = QueueAdapter()
        binding.recyclerQueue.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerQueue.adapter = queueAdapter

        MusicPlayerManager.addListener(queuePlaybackListener)

        // Drag to reorder & Swipe to remove from queue matching Echo Music
        val itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val fromPos = viewHolder.bindingAdapterPosition
                val toPos = target.bindingAdapterPosition
                if (fromPos != toPos && fromPos in queueItems.indices && toPos in queueItems.indices) {
                    val item = queueItems.removeAt(fromPos)
                    queueItems.add(toPos, item)
                    queueAdapter.notifyItemMoved(fromPos, toPos)
                    MusicPlayerManager.moveQueueItem(fromPos, toPos)
                    onQueueModified?.invoke(queueItems)
                    return true
                }
                return false
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                if (pos in 0 until queueItems.size) {
                    val removed = queueItems.removeAt(pos)
                    queueAdapter.notifyItemRemoved(pos)
                    binding.tvQueueCount.text = "(${queueItems.size} tracks)"
                    onQueueModified?.invoke(queueItems)
                    context?.let { ctx ->
                        MusicPlayerManager.removeFromQueue(ctx, removed.id)
                    }
                }
            }
        })
        itemTouchHelper.attachToRecyclerView(binding.recyclerQueue)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        MusicPlayerManager.removeListener(queuePlaybackListener)
        _binding = null
    }

    inner class QueueAdapter : RecyclerView.Adapter<QueueAdapter.QueueViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QueueViewHolder {
            val itemBinding = ItemMusicBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return QueueViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: QueueViewHolder, position: Int) {
            holder.bind(queueItems[position])
        }

        override fun getItemCount(): Int = queueItems.size

        inner class QueueViewHolder(private val itemBinding: ItemMusicBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(item: FileItem) {
                itemBinding.tvMusicTitle.text = item.name
                val artistText = item.artist ?: "Unknown Artist"
                val durationText = FileUtils.formatDuration(item.durationMs)
                itemBinding.tvMusicArtistDuration.text = "$artistText • $durationText"

                itemBinding.cardMusicItem.setOnClickListener {
                    onTrackSelected?.invoke(item)
                    dismiss()
                }

                itemBinding.btnMusicMenu.visibility = View.VISIBLE
                itemBinding.btnMusicMenu.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos in 0 until queueItems.size) {
                        val actions = arrayOf("❌  Remove from Queue", "▶  Play Now", "🎶  Add to Playlist")
                        MaterialAlertDialogBuilder(itemBinding.root.context)
                            .setTitle(item.name)
                            .setItems(actions) { _, which ->
                                when (which) {
                                    0 -> {
                                        val removed = queueItems.removeAt(pos)
                                        queueAdapter.notifyItemRemoved(pos)
                                        _binding?.tvQueueCount?.text = "(${queueItems.size} tracks)"
                                        onQueueModified?.invoke(queueItems)
                                        context?.let { ctx ->
                                            MusicPlayerManager.removeFromQueue(ctx, removed.id)
                                        }
                                    }
                                    1 -> {
                                        onTrackSelected?.invoke(item)
                                        dismiss()
                                    }
                                    2 -> {
                                        SongOptionsHelper.showAddToPlaylistDialog(itemBinding.root.context, item)
                                    }
                                }
                            }
                            .show()
                    }
                }
            }
        }
    }
}
