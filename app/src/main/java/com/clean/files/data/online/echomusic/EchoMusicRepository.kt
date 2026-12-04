package com.clean.files.data.online.echomusic

import com.clean.files.data.model.FileItem
import com.clean.files.data.online.SearchSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Main Repository for the Echo Music Online streaming experience.
 *
 * Provides high-level access to YouTube Music features:
 * - Search with filters (All, Songs, Videos, Albums, Artists, Playlists)
 * - Real-time type-ahead suggestions
 * - Home feeds ("India's Biggest Hits", "Quick Picks", "Trending Community Playlists")
 * - Explore feeds ("New Albums & Singles", "Moods & Genres", "Trending Charts")
 * - Smart Radio auto-queuing
 * - Stream resolution for native in-app playback
 */
class EchoMusicRepository {

    companion object {
        private val searchCache = mutableMapOf<String, EchoSearchResult>()
        private val cachedHomeSections = mutableMapOf<String, List<EchoSection>>()
        private var cachedExploreSections: List<EchoSection>? = null
    }

    /**
     * Search YouTube Music catalog.
     */
    suspend fun search(
        query: String,
        filter: EchoSearchFilter = EchoSearchFilter.ALL,
        continuation: String? = null
    ): EchoSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext EchoSearchResult(emptyList())

        val cacheKey = "${trimmed.lowercase()}_${filter.name}_${continuation ?: "init"}"
        val cached = searchCache[cacheKey]
        if (cached != null) return@withContext cached

        val result = EchoYouTubeClient.search(trimmed, filter, continuation)
        if (result.tracks.isNotEmpty()) {
            searchCache[cacheKey] = result
        }
        result
    }

    /**
     * Clear cached home and explore sections (used when user changes language/locale).
     */
    fun clearCache() {
        cachedHomeSections.clear()
        cachedExploreSections = null
        searchCache.clear()
    }

    /**
     * Fetch rich search suggestions for the search bar (direct songs and queries).
     */
    suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> = withContext(Dispatchers.IO) {
        EchoYouTubeClient.getRichSearchSuggestions(query)
    }

    /**
     * Fetch Home page sections organized identically to Echo Music:
     * - ⚡ Quick Picks (top tracks for active language)
     * - 📜 Featured Playlists & Collections (curated playlists for active language)
     * - 🔥 Chartbusters & Trending (viral songs for active language)
     * - 💿 New Releases & Singles (fresh releases for active language)
     */
    suspend fun getHomeSections(forceRefresh: Boolean = false): List<EchoSection> = withContext(Dispatchers.IO) {
        val lang = EchoYouTubeClient.activeLanguage
        val cacheKey = lang.code
        if (!forceRefresh && cachedHomeSections[cacheKey]?.isNotEmpty() == true) {
            return@withContext cachedHomeSections[cacheKey]!!
        }

        val sections = mutableListOf<EchoSection>()
        coroutineScope {
            val quickPicksDeferred = async {
                search(lang.searchHitsQuery, EchoSearchFilter.SONGS)
            }
            val playlistsDeferred = async {
                search(lang.searchPlaylistsQuery, EchoSearchFilter.PLAYLISTS)
            }
            val chartbustersDeferred = async {
                val q = if (lang == EchoLanguage.ALL) "Trending Music Hits" else "Trending ${lang.displayName} Songs"
                search(q, EchoSearchFilter.SONGS)
            }
            val newReleasesDeferred = async {
                search(lang.searchNewReleasesQuery, EchoSearchFilter.SONGS)
            }

            try {
                val qp = quickPicksDeferred.await()
                if (qp.tracks.isNotEmpty()) {
                    sections.add(
                        EchoSection(
                            title = "⚡ ${lang.displayName} Quick Picks",
                            subtitle = "Top picks in ${lang.displayName}",
                            items = qp.tracks.take(15)
                        )
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            try {
                val pl = playlistsDeferred.await()
                if (pl.tracks.isNotEmpty()) {
                    sections.add(
                        EchoSection(
                            title = "📜 Featured ${lang.displayName} Playlists",
                            subtitle = "Curated ${lang.displayName} collections & mixes",
                            items = pl.tracks.take(12)
                        )
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            try {
                val tr = chartbustersDeferred.await()
                if (tr.tracks.isNotEmpty()) {
                    sections.add(
                        EchoSection(
                            title = "🔥 ${lang.displayName} Chartbusters",
                            subtitle = "Most played songs right now",
                            items = tr.tracks.take(15)
                        )
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            try {
                val nr = newReleasesDeferred.await()
                if (nr.tracks.isNotEmpty()) {
                    sections.add(
                        EchoSection(
                            title = "💿 New ${lang.displayName} Releases",
                            subtitle = "Fresh singles and releases",
                            items = nr.tracks.take(12)
                        )
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // Fallback to YouTube Music browse endpoint if search feeds were empty
        if (sections.isEmpty()) {
            val ytSections = EchoYouTubeClient.getHomeSections()
            sections.addAll(ytSections)
        }

        if (sections.isNotEmpty()) {
            cachedHomeSections[cacheKey] = sections
        }
        sections
    }

    /**
     * Fetch Explore page sections (New Releases, Moods & Genres, Charts).
     */
    suspend fun getExploreSections(forceRefresh: Boolean = false): List<EchoSection> = withContext(Dispatchers.IO) {
        if (!forceRefresh && cachedExploreSections != null && cachedExploreSections!!.isNotEmpty()) {
            return@withContext cachedExploreSections!!
        }
        val sections = EchoYouTubeClient.getExploreSections()
        if (sections.isNotEmpty()) {
            cachedExploreSections = sections
        }
        sections
    }

    /**
     * Fetch all trending tracks across charts and hot picks matching active language.
     */
    suspend fun getTrendingTracks(): List<FileItem> = withContext(Dispatchers.IO) {
        val lang = EchoYouTubeClient.activeLanguage
        val query = if (lang == EchoLanguage.ALL) "Trending Music" else "Trending ${lang.displayName} Songs"
        val res = search(query, EchoSearchFilter.SONGS)
        if (res.tracks.isNotEmpty()) return@withContext res.tracks
        
        val home = getHomeSections()
        val trendingSection = home.find {
            it.title.contains("Trending", ignoreCase = true) ||
            it.title.contains("Hits", ignoreCase = true) ||
            it.title.contains("Chartbusters", ignoreCase = true)
        }
        trendingSection?.items ?: emptyList()
    }

    /**
     * Fetch new releases & fresh singles matching active language.
     */
    suspend fun getNewReleases(): List<FileItem> = withContext(Dispatchers.IO) {
        val lang = EchoYouTubeClient.activeLanguage
        val res = search(lang.searchNewReleasesQuery, EchoSearchFilter.SONGS)
        if (res.tracks.isNotEmpty()) return@withContext res.tracks

        val explore = getExploreSections()
        val newReleasesSection = explore.find {
            it.title.contains("New", ignoreCase = true) ||
            it.title.contains("Release", ignoreCase = true)
        }
        newReleasesSection?.items ?: emptyList()
    }

    /**
     * Fetch mood / genre tracks (Workout, Chill, Focus, Party, Romance, Sleep, etc.)
     */
    suspend fun getMoodTracks(mood: String): List<FileItem> = withContext(Dispatchers.IO) {
        val explore = getExploreSections()
        val moodSec = explore.find { it.title.contains("Mood", ignoreCase = true) }
        val foundItem = moodSec?.items?.find { it.name.contains(mood, ignoreCase = true) }
        if (foundItem != null) {
            val vId = EchoStreamResolver.extractVideoId(foundItem.path)
            if (vId != null) {
                val radio = EchoYouTubeClient.getRadioQueue(vId)
                if (radio.isNotEmpty()) return@withContext radio
            }
        }
        // Fallback: search query with mood
        val res = search("$mood Music", EchoSearchFilter.SONGS)
        res.tracks
    }

    /**
     * Gets similar tracks / radio queue for a playing track.
     */
    suspend fun getRadioTracks(track: FileItem): List<FileItem> = withContext(Dispatchers.IO) {
        val vId = EchoStreamResolver.extractVideoId(track.path)
            ?: EchoStreamResolver.extractVideoId(track.uri.toString())
        if (vId != null) {
            val radio = EchoYouTubeClient.getRadioQueue(vId)
            if (radio.isNotEmpty()) return@withContext radio
        }
        // Fallback: search by artist or title
        val query = if (!track.artist.isNullOrBlank() && track.artist != "Unknown Artist") {
            "${track.artist} Songs"
        } else {
            "${track.name} Music"
        }
        val res = search(query, EchoSearchFilter.SONGS)
        res.tracks.filter { it.name != track.name }
    }

    /**
     * Resolves playable audio stream URL for a track.
     */
    suspend fun resolvePlayableStream(track: FileItem): String? {
        val target = if (track.path.startsWith("http")) track.path else track.uri.toString()
        return EchoStreamResolver.resolveStream(target)
    }
}
