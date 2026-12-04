package com.clean.files.core.player

import android.content.Context
import android.net.Uri
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.providers.MusicProvider
import org.json.JSONArray
import org.json.JSONObject

data class CustomPlaylist(
    val id: Long,
    var name: String,
    val createdAt: Long,
    val tracks: MutableList<FileItem> = mutableListOf()
)

/**
 * Lightweight, persistent Custom Playlist, Favorites, and Recently Played Manager.
 * Features:
 * - Full playlist lifecycle: Create, Rename, Edit, Delete playlists
 * - Cross-provider tracks support: Audius, Jamendo, Archive, Local, Saavn
 * - Fast Favorites system: Liked Songs persistence
 * - Recently Played tracking
 * - Smart Playlist / Auto-Discovery support
 * - Survives process death and phone reboots via SharedPreferences JSON persistence
 */
object PlaylistManager {

    private const val PREFS_NAME = "clean_files_playlists_prefs"
    private const val KEY_PLAYLISTS_JSON = "key_playlists_data"
    private const val KEY_FAVORITES_JSON = "key_favorites_data"
    private const val KEY_RECENT_JSON = "key_recently_played_data"
    private const val KEY_SMART_DISCOVERY_ENABLED = "key_smart_discovery_enabled"
    const val SMART_DISCOVERY_PLAYLIST_NAME = "✨ Smart Discovery Mix"

    // ==========================================
    // PLAYLISTS MANAGEMENT
    // ==========================================

    fun getPlaylists(context: Context): List<CustomPlaylist> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_PLAYLISTS_JSON, null) ?: return emptyList()

        val list = mutableListOf<CustomPlaylist>()
        try {
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.optLong("id", System.currentTimeMillis())
                val name = obj.optString("name", "Playlist")
                val created = obj.optLong("createdAt", System.currentTimeMillis())

                val tracksList = mutableListOf<FileItem>()
                val tracksArray = obj.optJSONArray("tracks")
                if (tracksArray != null) {
                    for (j in 0 until tracksArray.length()) {
                        val tObj = tracksArray.getJSONObject(j)
                        val item = parseTrackJson(tObj)
                        if (item != null) tracksList.add(item)
                    }
                }
                list.add(CustomPlaylist(id, name, created, tracksList))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun savePlaylists(context: Context, playlists: List<CustomPlaylist>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        try {
            val array = JSONArray()
            for (pl in playlists) {
                val plObj = JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("createdAt", pl.createdAt)

                    val tracksArray = JSONArray()
                    for (t in pl.tracks) {
                        tracksArray.put(trackToJson(t))
                    }
                    put("tracks", tracksArray)
                }
                array.put(plObj)
            }
            prefs.edit().putString(KEY_PLAYLISTS_JSON, array.toString()).apply()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun createPlaylist(context: Context, name: String, initialTrack: FileItem? = null): CustomPlaylist {
        val playlists = getPlaylists(context).toMutableList()
        val newId = System.currentTimeMillis()
        val tracks = if (initialTrack != null) mutableListOf(initialTrack) else mutableListOf()
        val pl = CustomPlaylist(newId, name.trim().ifEmpty { "My Playlist" }, newId, tracks)
        playlists.add(0, pl)
        savePlaylists(context, playlists)
        return pl
    }

    fun renamePlaylist(context: Context, playlistId: Long, newName: String): Boolean {
        val playlists = getPlaylists(context).toMutableList()
        val target = playlists.find { it.id == playlistId } ?: return false
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        target.name = trimmed
        savePlaylists(context, playlists)
        return true
    }

    fun addTrackToPlaylist(context: Context, playlistId: Long, track: FileItem): Boolean {
        val playlists = getPlaylists(context).toMutableList()
        val target = playlists.find { it.id == playlistId } ?: return false
        if (!target.tracks.any { it.id == track.id || it.path == track.path }) {
            target.tracks.add(track)
            savePlaylists(context, playlists)
            return true
        }
        return false
    }

    fun removeTrackFromPlaylist(context: Context, playlistId: Long, trackId: Long) {
        val playlists = getPlaylists(context).toMutableList()
        val target = playlists.find { it.id == playlistId } ?: return
        target.tracks.removeAll { it.id == trackId }
        savePlaylists(context, playlists)
    }

    fun deletePlaylist(context: Context, playlistId: Long) {
        val playlists = getPlaylists(context).toMutableList()
        playlists.removeAll { it.id == playlistId }
        savePlaylists(context, playlists)
    }

    // ==========================================
    // RECENTLY PLAYED TRACKS
    // ==========================================

    fun getRecentlyPlayed(context: Context): List<FileItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_RECENT_JSON, null) ?: return emptyList()
        val list = mutableListOf<FileItem>()
        try {
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                val tObj = array.getJSONObject(i)
                val item = parseTrackJson(tObj)
                if (item != null) list.add(item)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun addRecentlyPlayed(context: Context, track: FileItem) {
        val current = getRecentlyPlayed(context).toMutableList()
        current.removeAll { it.id == track.id || it.path == track.path }
        current.add(0, track)
        // Keep top 30 recently played
        val trimmed = if (current.size > 30) current.subList(0, 30) else current

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        try {
            val array = JSONArray()
            for (item in trimmed) {
                array.put(trackToJson(item))
            }
            prefs.edit().putString(KEY_RECENT_JSON, array.toString()).apply()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // ==========================================
    // SMART PLAYLIST / AUTO-DISCOVERY
    // ==========================================

    fun isSmartDiscoveryEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SMART_DISCOVERY_ENABLED, true)
    }

    fun setSmartDiscoveryEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_SMART_DISCOVERY_ENABLED, enabled).apply()
    }

    fun updateSmartDiscoveryTracks(context: Context, newTracks: List<FileItem>) {
        if (!isSmartDiscoveryEnabled(context) || newTracks.isEmpty()) return
        val playlists = getPlaylists(context).toMutableList()
        var smart = playlists.find { it.name == SMART_DISCOVERY_PLAYLIST_NAME }
        if (smart == null) {
            smart = CustomPlaylist(
                id = -9999L,
                name = SMART_DISCOVERY_PLAYLIST_NAME,
                createdAt = System.currentTimeMillis(),
                tracks = mutableListOf()
            )
            playlists.add(0, smart)
        }
        for (track in newTracks) {
            if (!smart.tracks.any { it.name.equals(track.name, ignoreCase = true) }) {
                smart.tracks.add(track)
            }
        }
        // Cap smart playlist to 50 tracks
        if (smart.tracks.size > 50) {
            val sub = smart.tracks.subList(smart.tracks.size - 50, smart.tracks.size)
            smart.tracks.clear()
            smart.tracks.addAll(sub)
        }
        savePlaylists(context, playlists)
    }

    // ==========================================
    // FAVORITES SYSTEM (LIKED SONGS)
    // ==========================================

    fun getFavorites(context: Context): List<FileItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_FAVORITES_JSON, null) ?: return emptyList()
        val favorites = mutableListOf<FileItem>()
        try {
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                val tObj = array.getJSONObject(i)
                val item = parseTrackJson(tObj)
                if (item != null) favorites.add(item)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return favorites
    }

    fun isFavorite(context: Context, trackId: Long): Boolean {
        val list = getFavorites(context)
        return list.any { it.id == trackId }
    }

    fun toggleFavorite(context: Context, track: FileItem): Boolean {
        val favorites = getFavorites(context).toMutableList()
        val foundIdx = favorites.indexOfFirst { it.id == track.id || it.path == track.path }
        val isNowFav: Boolean
        if (foundIdx >= 0) {
            favorites.removeAt(foundIdx)
            isNowFav = false
        } else {
            favorites.add(0, track)
            isNowFav = true
        }
        saveFavorites(context, favorites)
        return isNowFav
    }

    private fun saveFavorites(context: Context, favorites: List<FileItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        try {
            val array = JSONArray()
            for (f in favorites) {
                array.put(trackToJson(f))
            }
            prefs.edit().putString(KEY_FAVORITES_JSON, array.toString()).apply()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // ==========================================
    // JSON SERIALIZATION HELPERS
    // ==========================================

    fun trackToJson(t: FileItem): JSONObject {
        val provider = MusicProvider.resolveProvider(t)
        return JSONObject().apply {
            put("id", t.id)
            put("uri", t.uri.toString())
            put("name", t.name)
            put("path", t.path)
            put("size", t.size)
            put("dateModified", t.dateModified)
            put("mimeType", t.mimeType)
            put("durationMs", t.durationMs)
            put("artist", t.artist ?: "")
            put("album", t.album ?: "")
            put("category", t.category.name)
            put("albumArtUrl", t.albumArtUrl ?: "")
            put("provider", provider.name)
        }
    }

    fun parseTrackJson(tObj: JSONObject): FileItem? {
        return try {
            val uriStr = tObj.optString("uri", "")
            val path = tObj.optString("path", uriStr)
            val cat = try {
                FileCategory.valueOf(tObj.optString("category", "AUDIO"))
            } catch (e: Exception) {
                FileCategory.AUDIO
            }
            FileItem(
                id = tObj.optLong("id", 0L),
                uri = Uri.parse(uriStr.ifEmpty { path }),
                name = tObj.optString("name", "Unknown"),
                path = path,
                size = tObj.optLong("size", 0L),
                dateModified = tObj.optLong("dateModified", 0L),
                mimeType = tObj.optString("mimeType", "audio/mpeg"),
                isDirectory = false,
                durationMs = tObj.optLong("durationMs", 0L),
                artist = tObj.optString("artist", "").ifEmpty { null },
                album = tObj.optString("album", "").ifEmpty { null },
                category = cat,
                albumArtUrl = tObj.optString("albumArtUrl", "").ifEmpty { null }
            )
        } catch (e: Exception) {
            null
        }
    }
}
