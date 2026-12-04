package com.clean.files.data.online

import com.clean.files.data.model.FileItem

/**
 * Search suggestion item for Echo Music.
 * Supports:
 * - Live query text completions
 * - Direct playable song/artist cards
 * - Recent search history
 */
data class SearchSuggestion(
    val title: String,
    val subtitle: String = "",
    val type: String = "query", // "query", "song", "recent", "artist", "album"
    val directTrack: FileItem? = null,
    val artworkUrl: String? = null
)
