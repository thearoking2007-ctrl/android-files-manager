package com.clean.files.ui.music

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.clean.files.R
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.SearchSuggestion
import com.clean.files.databinding.ItemSearchSuggestionBinding

/**
 * Search Suggestions Adapter matching EchoMusic:
 * - Direct playable song cards with high-res thumbnails and play buttons
 * - Live YouTube Music query text completions
 * - Recent search history with quick clear
 */
class SearchSuggestionsAdapter(
    private val onSuggestionClick: (SearchSuggestion) -> Unit,
    var onDeleteRecentClick: ((SearchSuggestion) -> Unit)? = null,
    var onDirectTrackPlay: ((FileItem) -> Unit)? = null
) : RecyclerView.Adapter<SearchSuggestionsAdapter.SuggestionViewHolder>() {

    constructor(
        onSuggestionClick: (SearchSuggestion) -> Unit
    ) : this(onSuggestionClick, null, null)

    constructor(
        onSuggestionClick: (SearchSuggestion) -> Unit,
        onDeleteRecentClick: ((SearchSuggestion) -> Unit)?
    ) : this(onSuggestionClick, onDeleteRecentClick, null)

    private val suggestions = mutableListOf<SearchSuggestion>()

    fun submitList(list: List<SearchSuggestion>) {
        suggestions.clear()
        suggestions.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SuggestionViewHolder {
        val binding = ItemSearchSuggestionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SuggestionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SuggestionViewHolder, position: Int) {
        holder.bind(suggestions[position])
    }

    override fun getItemCount(): Int = suggestions.size

    inner class SuggestionViewHolder(private val binding: ItemSearchSuggestionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SearchSuggestion) {
            val isDirectSong = item.directTrack != null
            val isRecent = item.type.equals("recent", ignoreCase = true)

            binding.tvSuggestionText.text = item.title
            binding.tvSuggestionType.text = item.subtitle.ifEmpty {
                when {
                    isDirectSong -> "YouTube Music • Tap to Play"
                    isRecent -> "Recent Search"
                    else -> "Search YouTube Music"
                }
            }

            if (isDirectSong) {
                // Show thumbnail card for direct track
                binding.cardSuggestionThumb.visibility = View.VISIBLE
                binding.ivSuggestionIcon.visibility = View.GONE
                val art = item.artworkUrl ?: item.directTrack?.albumArtUrl
                binding.ivSuggestionThumb.load(art) {
                    crossfade(true)
                    placeholder(R.drawable.ic_music)
                    error(R.drawable.ic_music)
                }

                // Show play button
                binding.btnSuggestionAction.visibility = View.VISIBLE
                binding.btnSuggestionAction.setImageResource(R.drawable.ic_play)
                binding.btnSuggestionAction.setOnClickListener {
                    item.directTrack?.let { onDirectTrackPlay?.invoke(it) } ?: onSuggestionClick(item)
                }
                binding.btnSuggestionRemove.visibility = View.GONE
            } else {
                // Query or Recent item
                binding.cardSuggestionThumb.visibility = View.GONE
                binding.ivSuggestionIcon.visibility = View.VISIBLE
                binding.btnSuggestionAction.visibility = View.GONE

                val iconRes = if (isRecent) R.drawable.ic_recents else R.drawable.ic_search
                binding.ivSuggestionIcon.setImageResource(iconRes)

                // Show remove button for recent searches
                if (isRecent && onDeleteRecentClick != null) {
                    binding.btnSuggestionRemove.visibility = View.VISIBLE
                    binding.btnSuggestionRemove.setOnClickListener {
                        val pos = bindingAdapterPosition
                        if (pos != RecyclerView.NO_POSITION) {
                            onDeleteRecentClick?.invoke(item)
                        }
                    }
                } else {
                    binding.btnSuggestionRemove.visibility = View.GONE
                }
            }

            binding.root.setOnClickListener {
                if (isDirectSong && item.directTrack != null && onDirectTrackPlay != null) {
                    onDirectTrackPlay?.invoke(item.directTrack)
                } else {
                    onSuggestionClick(item)
                }
            }
        }
    }
}
