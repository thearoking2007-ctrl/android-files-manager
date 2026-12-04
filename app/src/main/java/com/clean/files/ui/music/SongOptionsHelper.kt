package com.clean.files.ui.music

import android.content.Context
import android.content.Intent
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.clean.files.R
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.core.player.PlaylistManager
import com.clean.files.core.utils.FileUtils
import com.clean.files.data.model.FileItem
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object SongOptionsHelper {

    fun showSongOptions(context: Context, song: FileItem, onPlayRequested: ((FileItem) -> Unit)? = null) {
        val isFav = PlaylistManager.isFavorite(context, song.id)
        val favLabel = if (isFav) "💔  Remove from Favorites" else "❤️  Add to Favorites"
        val options = arrayOf(
            "▶  Play Now",
            "➕  Add to Queue",
            "⏭  Play Next",
            "📻  Start Radio",
            favLabel,
            "🎶  Add to Playlist",
            "📤  Share Song",
            "ℹ  Track Info"
        )

        MaterialAlertDialogBuilder(context)
            .setTitle(song.name)
            .setItems(options) { dialog, which ->
                when (which) {
                    0 -> { // Play Now
                        if (onPlayRequested != null) {
                            onPlayRequested(song)
                        } else {
                            MusicPlayerManager.playTrack(context, song)
                        }
                    }
                    1 -> { // Add to Queue
                        MusicPlayerManager.addToQueue(context, song)
                    }
                    2 -> { // Play Next
                        MusicPlayerManager.playNext(context, song)
                    }
                    3 -> { // Start Radio
                        MusicPlayerManager.playTrack(context, song)
                        MusicPlayerManager.autoQueueSimilarVibe(context, song, forceRefresh = true)
                        Toast.makeText(context, "📻 Radio started for ${song.name}", Toast.LENGTH_SHORT).show()
                    }
                    4 -> { // Favorite Toggle
                        val nowFav = PlaylistManager.toggleFavorite(context, song)
                        Toast.makeText(context, if (nowFav) "Added to Favorites ❤️" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
                    }
                    5 -> { // Add to Playlist
                        showAddToPlaylistDialog(context, song)
                    }
                    6 -> { // Share
                        try {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = song.mimeType
                                putExtra(Intent.EXTRA_SUBJECT, song.name)
                                if (song.path.startsWith("http")) {
                                    putExtra(Intent.EXTRA_TEXT, "${song.name} - ${song.artist ?: ""}\nStream: ${song.path}")
                                } else {
                                    putExtra(Intent.EXTRA_STREAM, song.uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share ${song.name}"))
                        } catch (e: Exception) {
                            Toast.makeText(context, "Unable to share", Toast.LENGTH_SHORT).show()
                        }
                    }
                    7 -> { // Track Info
                        showTrackInfoDialog(context, song)
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showAddToPlaylistDialog(context: Context, song: FileItem) {
        val existingPlaylists = PlaylistManager.getPlaylists(context)
        val items = mutableListOf<String>()
        items.add("➕  Create New Playlist")
        for (pl in existingPlaylists) {
            items.add("🎵  ${pl.name} (${pl.tracks.size} songs)")
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Add to Playlist")
            .setItems(items.toTypedArray()) { dialog, which ->
                if (which == 0) {
                    // Create New Playlist
                    showCreatePlaylistDialog(context, song)
                } else {
                    val targetPl = existingPlaylists[which - 1]
                    val added = PlaylistManager.addTrackToPlaylist(context, targetPl.id, song)
                    if (added) {
                        Toast.makeText(context, "Added to '${targetPl.name}'", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Already in '${targetPl.name}'", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showCreatePlaylistDialog(context: Context, initialSong: FileItem? = null, onCreated: (() -> Unit)? = null) {
        val input = EditText(context).apply {
            hint = "Playlist Name"
            setSingleLine()
            setPadding(48, 32, 48, 32)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("New Playlist")
            .setView(input)
            .setPositiveButton("Create") { dialog, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    val pl = PlaylistManager.createPlaylist(context, name, initialSong)
                    Toast.makeText(context, "Created playlist '${pl.name}'", Toast.LENGTH_SHORT).show()
                    onCreated?.invoke()
                } else {
                    Toast.makeText(context, "Playlist name cannot be empty", Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showTrackInfoDialog(context: Context, song: FileItem) {
        val details = buildString {
            append("Title: ").append(song.name).append("\n\n")
            append("Artist: ").append(song.artist ?: "Unknown").append("\n\n")
            append("Album: ").append(song.album ?: "Unknown").append("\n\n")
            append("Duration: ").append(FileUtils.formatDuration(song.durationMs)).append("\n\n")
            append("Format: ").append(song.mimeType).append("\n\n")
            if (song.size > 0) {
                append("Size: ").append(FileUtils.formatBytes(song.size)).append("\n\n")
            }
            append("Location: ").append(if (song.path.startsWith("http")) "Online Stream (320kbps)" else song.path)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Track Information")
            .setMessage(details)
            .setPositiveButton("OK", null)
            .show()
    }

    fun showManagePlaylistsDialog(context: Context, onPlayPlaylist: ((List<FileItem>) -> Unit)? = null) {
        val playlists = PlaylistManager.getPlaylists(context)
        val items = mutableListOf<String>()
        items.add("➕  Create New Playlist")
        for (pl in playlists) {
            items.add("🎵  ${pl.name} (${pl.tracks.size} songs)")
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Playlists")
            .setItems(items.toTypedArray()) { dialog, which ->
                if (which == 0) {
                    showCreatePlaylistDialog(context, null) {
                        showManagePlaylistsDialog(context, onPlayPlaylist)
                    }
                } else {
                    val targetPl = playlists[which - 1]
                    val actions = arrayOf("▶  Play All Songs", "✏️  Rename Playlist", "🗑  Delete Playlist")
                    MaterialAlertDialogBuilder(context)
                        .setTitle(targetPl.name)
                        .setItems(actions) { _, actIdx ->
                            when (actIdx) {
                                0 -> {
                                    if (targetPl.tracks.isEmpty()) {
                                        Toast.makeText(context, "Playlist '${targetPl.name}' is empty. Hold any song to add!", Toast.LENGTH_SHORT).show()
                                    } else {
                                        if (onPlayPlaylist != null) {
                                            onPlayPlaylist(targetPl.tracks)
                                        } else {
                                            MusicPlayerManager.playTrack(context, targetPl.tracks.first(), queue = targetPl.tracks)
                                        }
                                        Toast.makeText(context, "Playing '${targetPl.name}'", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                1 -> {
                                    val input = EditText(context).apply {
                                        setText(targetPl.name)
                                        selectAll()
                                    }
                                    MaterialAlertDialogBuilder(context)
                                        .setTitle("Rename Playlist")
                                        .setView(input)
                                        .setPositiveButton(R.string.save) { _, _ ->
                                            val newName = input.text.toString().trim()
                                            if (newName.isNotEmpty() && newName != targetPl.name) {
                                                PlaylistManager.renamePlaylist(context, targetPl.id, newName)
                                                Toast.makeText(context, "Renamed to '$newName'", Toast.LENGTH_SHORT).show()
                                                showManagePlaylistsDialog(context, onPlayPlaylist)
                                            }
                                        }
                                        .setNegativeButton(R.string.cancel, null)
                                        .show()
                                }
                                2 -> {
                                    PlaylistManager.deletePlaylist(context, targetPl.id)
                                    Toast.makeText(context, "Deleted '${targetPl.name}'", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
