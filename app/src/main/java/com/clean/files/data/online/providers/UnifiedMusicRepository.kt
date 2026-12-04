package com.clean.files.data.online.providers

import android.content.Context
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.echomusic.EchoMusicRepository
import com.clean.files.data.online.echomusic.EchoSearchFilter
import com.clean.files.data.online.echomusic.EchoStreamResolver
import com.clean.files.data.repository.FileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DiscoveryFeedData(
    val recentlyPlayed: List<FileItem>,
    val trendingTracks: List<FileItem>,
    val newDiscoveries: List<FileItem>,
    val recommendedTracks: List<FileItem>
)

/**
 * Unified Repository backing the Echo Music streaming engine.
 *
 * All online music requests are routed directly to the native Echo Music
 * YouTube Music engine (InnerTube & direct audio stream extraction).
 */
class UnifiedMusicRepository(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "unified_music_provider_prefs"
        private const val KEY_SELECTED_PROVIDER = "key_selected_music_provider"

        fun getSelectedProvider(context: Context): MusicProvider = MusicProvider.ECHO

        fun setSelectedProvider(context: Context, provider: MusicProvider) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_SELECTED_PROVIDER, provider.name).apply()
        }

        fun deduplicateTracks(tracks: List<FileItem>): List<FileItem> {
            val seen = mutableSetOf<String>()
            val result = mutableListOf<FileItem>()
            for (track in tracks) {
                val cleanTitle = UnifiedSearchQueryHelper.normalizeTitle(track.name)
                    .lowercase()
                    .replace(Regex("[^a-z0-9]"), "")
                    .trim()
                val cleanArtist = (track.artist ?: "")
                    .lowercase()
                    .replace(Regex("[^a-z0-9]"), "")
                    .trim()
                val key = if (cleanTitle.length >= 2) "$cleanTitle|$cleanArtist" else "${track.name}|${track.artist}"
                if (seen.add(key)) {
                    result.add(track)
                }
            }
            return result
        }
    }

    private val echoRepo = EchoMusicRepository()
    private val fileRepository = FileRepository(context)

    /**
     * Unified search routed to Echo Music.
     */
    suspend fun search(
        query: String,
        provider: MusicProvider = MusicProvider.ECHO,
        language: String = "English",
        page: Int = 1,
        typeFilter: String = "ALL"
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        if (provider == MusicProvider.LOCAL) {
            val local = fileRepository.getMusic()
            return@withContext local.filter {
                it.name.contains(trimmed, ignoreCase = true) ||
                        (it.artist?.contains(trimmed, ignoreCase = true) == true) ||
                        (it.album?.contains(trimmed, ignoreCase = true) == true)
            }
        }

        val filter = when (typeFilter.uppercase()) {
            "SONGS" -> EchoSearchFilter.SONGS
            "VIDEOS" -> EchoSearchFilter.VIDEOS
            "ALBUMS" -> EchoSearchFilter.ALBUMS
            "ARTISTS" -> EchoSearchFilter.ARTISTS
            "PLAYLISTS" -> EchoSearchFilter.PLAYLISTS
            else -> EchoSearchFilter.ALL
        }

        val searchResult = echoRepo.search(trimmed, filter)
        searchResult.tracks
    }

    /**
     * Auto-queue / radio recommendations for a currently playing track.
     */
    suspend fun getRecommendations(
        track: FileItem,
        vibe: String = "MORE_LIKE_THIS"
    ): List<FileItem> = withContext(Dispatchers.IO) {
        echoRepo.getRadioTracks(track)
    }

    /**
     * Fetch trending / popular tracks.
     */
    suspend fun getPopularTracks(
        vibe: String = "Trending",
        language: String = "English",
        page: Int = 1
    ): List<FileItem> = withContext(Dispatchers.IO) {
        if (vibe.contains("Trend", ignoreCase = true) || vibe.contains("Top", ignoreCase = true) || vibe.contains("Hit", ignoreCase = true)) {
            echoRepo.getTrendingTracks()
        } else if (vibe.contains("New", ignoreCase = true) || vibe.contains("Release", ignoreCase = true)) {
            echoRepo.getNewReleases()
        } else {
            echoRepo.getMoodTracks(vibe)
        }
    }

    suspend fun getTrendingTracks(language: String = "English", page: Int = 1): List<FileItem> = withContext(Dispatchers.IO) {
        echoRepo.getTrendingTracks()
    }

    suspend fun getNewDiscoveries(language: String = "English", page: Int = 1): List<FileItem> = withContext(Dispatchers.IO) {
        echoRepo.getNewReleases()
    }

    suspend fun getDiscoveryFeed(language: String = "English"): DiscoveryFeedData = withContext(Dispatchers.IO) {
        val trending = echoRepo.getTrendingTracks()
        val newReleases = echoRepo.getNewReleases()
        val recommended = echoRepo.getHomeSections().firstOrNull()?.items ?: emptyList()
        DiscoveryFeedData(
            recentlyPlayed = emptyList(),
            trendingTracks = trending,
            newDiscoveries = newReleases,
            recommendedTracks = recommended
        )
    }

    /**
     * Resolves a direct audio stream URL for playback.
     */
    suspend fun resolveStreamUrl(track: FileItem): String? {
        return echoRepo.resolvePlayableStream(track)
    }
}
