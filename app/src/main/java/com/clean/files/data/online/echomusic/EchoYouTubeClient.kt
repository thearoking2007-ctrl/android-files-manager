package com.clean.files.data.online.echomusic

import android.net.Uri
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.SearchSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Filter options for Echo Music search.
 */
enum class EchoSearchFilter(val label: String, val params: String?) {
    ALL("All", null),
    SONGS("Songs", "Eg-KAQwIARAUGAMgAQ%3D%3D"),
    VIDEOS("Videos", "Eg-KAQwIABABGAMgAQ%3D%3D"),
    ALBUMS("Albums", "Eg-KAQwBAhABGAMgAQ%3D%3D"),
    ARTISTS("Artists", "Eg-KAQwIAhABGAMgAQ%3D%3D"),
    PLAYLISTS("Playlists", "Eg-KAQwIABAAGAMgAQ%3D%3D")
}

data class EchoSection(
    val title: String,
    val subtitle: String? = null,
    val browseId: String? = null,
    val params: String? = null,
    val items: List<FileItem> = emptyList()
)

data class EchoSearchResult(
    val tracks: List<FileItem>,
    val continuationToken: String? = null
)

/**
 * YouTube Music InnerTube Client matching EchoMusic (iad1tya/Echo-Music).
 *
 * Uses official WEB_REMIX YouTube Music endpoints:
 * - Direct YouTube Music catalog access
 * - No API key required, zero quota limits
 * - High-speed search, suggestions, Home, Explore, Moods & Genres, and radio queues
 */
object EchoYouTubeClient {

    private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    var activeLanguage: EchoLanguage = EchoLanguage.HINDI

    private fun createBaseContext(): JSONObject {
        val client = JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", "1.20260213.01.00")
            put("gl", activeLanguage.gl)
            put("hl", activeLanguage.hl)
        }
        return JSONObject().apply {
            put("client", client)
        }
    }

    private fun postJson(endpoint: String, requestJson: JSONObject): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("$BASE_URL/$endpoint")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                doInput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Origin", "https://music.youtube.com")
                setRequestProperty("Referer", "https://music.youtube.com/")
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(requestJson.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { reader ->
                    JSONObject(reader.readText())
                }
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Search YouTube Music directly.
     */
    suspend fun search(
        query: String,
        filter: EchoSearchFilter = EchoSearchFilter.ALL,
        continuation: String? = null
    ): EchoSearchResult = withContext(Dispatchers.IO) {
        val req = JSONObject().apply {
            put("context", createBaseContext())
            if (continuation != null) {
                put("continuation", continuation)
            } else {
                put("query", query)
                filter.params?.let { put("params", it) }
            }
        }

        val json = postJson("search", req) ?: return@withContext EchoSearchResult(emptyList())
        parseSearchResults(json)
    }

    /**
     * Parse items from search response.
     */
    fun parseSearchResults(json: JSONObject): EchoSearchResult {
        val tracks = mutableListOf<FileItem>()
        var continuationToken: String? = null

        try {
            val sectionList = json.optJSONObject("contents")
                ?.optJSONObject("tabbedSearchResultsRenderer")
                ?.optJSONArray("tabs")
                ?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")

            if (sectionList != null) {
                for (i in 0 until sectionList.length()) {
                    val sec = sectionList.optJSONObject(i) ?: continue

                    // Check musicCardShelfRenderer (Top result card)
                    val card = sec.optJSONObject("musicCardShelfRenderer")
                    if (card != null) {
                        val cardItem = parseCardShelfItem(card)
                        if (cardItem != null) tracks.add(cardItem)

                        // Check contents inside card shelf
                        val cardContents = card.optJSONArray("contents")
                        if (cardContents != null) {
                            for (j in 0 until cardContents.length()) {
                                val item = cardContents.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer")
                                if (item != null) {
                                    val track = parseResponsiveListItem(item)
                                    if (track != null) tracks.add(track)
                                }
                            }
                        }
                    }

                    // Check musicShelfRenderer (Standard sections)
                    val shelf = sec.optJSONObject("musicShelfRenderer")
                    if (shelf != null) {
                        val shelfContents = shelf.optJSONArray("contents")
                        if (shelfContents != null) {
                            for (j in 0 until shelfContents.length()) {
                                val item = shelfContents.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer")
                                if (item != null) {
                                    val track = parseResponsiveListItem(item)
                                    if (track != null) tracks.add(track)
                                }
                            }
                        }
                        shelf.optJSONArray("continuations")?.optJSONObject(0)
                            ?.optJSONObject("nextContinuationData")
                            ?.optString("continuation")?.let {
                                if (it.isNotEmpty()) continuationToken = it
                            }
                    }

                    // Check itemSectionRenderer
                    val itemSection = sec.optJSONObject("itemSectionRenderer")
                    if (itemSection != null) {
                        val contents = itemSection.optJSONArray("contents")
                        if (contents != null) {
                            for (j in 0 until contents.length()) {
                                val item = contents.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer")
                                if (item != null) {
                                    val track = parseResponsiveListItem(item)
                                    if (track != null) tracks.add(track)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return EchoSearchResult(deduplicateTracks(tracks), continuationToken)
    }

    /**
     * Parses a top result card shelf.
     */
    private fun parseCardShelfItem(card: JSONObject): FileItem? {
        try {
            val title = extractRunsText(card.optJSONObject("title")?.optJSONArray("runs"))
            val subtitle = extractRunsText(card.optJSONObject("subtitle")?.optJSONArray("runs"))
            val thumbnail = extractThumbnailUrl(card.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))

            var videoId: String? = null
            card.optJSONArray("buttons")?.let { btns ->
                for (b in 0 until btns.length()) {
                    val playBtn = btns.optJSONObject(b)?.optJSONObject("buttonRenderer")
                    val cmd = playBtn?.optJSONObject("command")?.optJSONObject("watchEndpoint")
                    if (cmd != null && cmd.has("videoId")) {
                        videoId = cmd.optString("videoId")
                        break
                    }
                }
            }

            if (title.isBlank()) return null
            val effectiveId = videoId ?: ("card_" + title.hashCode())
            val path = "https://music.youtube.com/watch?v=$effectiveId"

            return FileItem(
                id = effectiveId.hashCode().toLong(),
                uri = Uri.parse(path),
                name = title,
                path = path,
                size = 0L,
                dateModified = System.currentTimeMillis() / 1000,
                mimeType = "audio/youtube_echo",
                durationMs = 210000L,
                artist = subtitle.ifBlank { "Top Result" },
                album = "YouTube Music",
                category = FileCategory.AUDIO,
                albumArtUrl = thumbnail
            )
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * Parse a standard musicResponsiveListItemRenderer into FileItem.
     */
    fun parseResponsiveListItem(item: JSONObject): FileItem? {
        try {
            val flexCols = item.optJSONArray("flexColumns") ?: return null
            if (flexCols.length() == 0) return null

            // Column 0: Title & WatchEndpoint
            val col0 = flexCols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            val title = extractRunsText(col0?.optJSONObject("text")?.optJSONArray("runs"))
            if (title.isBlank()) return null

            // Column 1: Artist, Album, Duration
            var artist = "Unknown Artist"
            var album = "YouTube Music"
            var durationMs = 180000L

            if (flexCols.length() > 1) {
                val col1 = flexCols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                val runs = col1?.optJSONObject("text")?.optJSONArray("runs")
                if (runs != null && runs.length() > 0) {
                    val parts = mutableListOf<String>()
                    for (r in 0 until runs.length()) {
                        val txt = runs.optJSONObject(r)?.optString("text")?.trim() ?: ""
                        if (txt.isNotEmpty() && txt != "•" && txt != "·") {
                            parts.add(txt)
                        }
                    }
                    if (parts.isNotEmpty()) artist = parts[0]
                    if (parts.size > 1 && !parts[1].contains(":")) album = parts[1]
                    for (p in parts) {
                        if (p.contains(":")) {
                            durationMs = parseDurationStringToMs(p)
                            break
                        }
                    }
                }
            }

            // Video ID
            var videoId: String? = null
            val itemData = item.optJSONObject("playlistItemData")
            if (itemData != null && itemData.has("videoId")) {
                videoId = itemData.optString("videoId").takeIf { it.isNotBlank() }
            }
            if (videoId == null) {
                val nav = item.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
                if (nav != null && nav.has("videoId")) {
                    videoId = nav.optString("videoId").takeIf { it.isNotBlank() }
                }
            }
            if (videoId == null) {
                val col0Nav = col0?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)
                    ?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
                if (col0Nav != null && col0Nav.has("videoId")) {
                    videoId = col0Nav.optString("videoId").takeIf { it.isNotBlank() }
                }
            }
            if (videoId == null) {
                val overlayPlay = item.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                if (overlayPlay != null && overlayPlay.has("videoId")) {
                    videoId = overlayPlay.optString("videoId").takeIf { it.isNotBlank() }
                }
            }
            if (videoId == null) {
                val doubleTap = item.optJSONObject("doubleTapCommand")?.optJSONObject("watchEndpoint")
                if (doubleTap != null && doubleTap.has("videoId")) {
                    videoId = doubleTap.optString("videoId").takeIf { it.isNotBlank() }
                }
            }

            var playlistId: String? = null
            if (videoId == null) {
                val overlayNav = item.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                playlistId = overlayNav?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")?.takeIf { it.isNotBlank() }
                    ?: overlayNav?.optJSONObject("watchEndpoint")?.optString("playlistId")?.takeIf { it.isNotBlank() }
            }
            if (videoId == null && playlistId == null) {
                val browseId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                if (browseId != null && (browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("RDAMPL"))) {
                    playlistId = browseId.removePrefix("VL")
                }
            }

            val path = if (videoId != null) {
                "https://music.youtube.com/watch?v=$videoId"
            } else if (playlistId != null) {
                "https://music.youtube.com/playlist?list=$playlistId"
            } else {
                "https://music.youtube.com/search?q=" + URLEncoder.encode("$title $artist", "UTF-8")
            }
            val effectiveId = videoId ?: playlistId ?: (title + "_" + artist).hashCode().toString()

            // Thumbnail
            val thumbnail = extractThumbnailUrl(item.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))

            return FileItem(
                id = effectiveId.hashCode().toLong(),
                uri = Uri.parse(path),
                name = title,
                path = path,
                size = 0L,
                dateModified = System.currentTimeMillis() / 1000,
                mimeType = "audio/youtube_echo",
                durationMs = durationMs,
                artist = artist,
                album = album,
                category = FileCategory.AUDIO,
                albumArtUrl = thumbnail
            )
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * Fetch YouTube Music real-time search suggestions.
     */
    /**
     * Fetch rich YouTube Music suggestions matching EchoMusic:
     * - Direct playable song/artist cards
     * - Query text completions
     */
     suspend fun getRichSearchSuggestions(query: String): List<SearchSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val results = mutableListOf<SearchSuggestion>()
        val seenTitles = mutableSetOf<String>()

        try {
            val req = JSONObject().apply {
                put("context", createBaseContext())
                put("input", trimmed)
            }
            val json = postJson("music/get_search_suggestions", req)
            if (json != null) {
                val contents = json.optJSONArray("contents")
                if (contents != null) {
                    for (c in 0 until contents.length()) {
                        val sec = contents.optJSONObject(c)?.optJSONObject("searchSuggestionsSectionRenderer") ?: continue
                        val items = sec.optJSONArray("contents") ?: continue
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i) ?: continue

                            // 1. Direct Track / Video Card suggestion
                            val responsiveItem = item.optJSONObject("musicResponsiveListItemRenderer")
                            if (responsiveItem != null) {
                                val track = parseResponsiveListItem(responsiveItem)
                                if (track != null && seenTitles.add(track.name.lowercase())) {
                                    val durStr = if (track.durationMs > 0) " • ${track.durationMs / 60000}:${String.format("%02d", (track.durationMs % 60000) / 1000)}" else ""
                                    results.add(
                                        SearchSuggestion(
                                            title = track.name,
                                            subtitle = "${track.artist ?: "YouTube Music"}$durStr",
                                            type = "song",
                                            directTrack = track,
                                            artworkUrl = track.albumArtUrl
                                        )
                                    )
                                }
                                continue
                            }

                            // 2. Query text completion suggestion
                            val queryItem = item.optJSONObject("searchSuggestionRenderer")
                            if (queryItem != null) {
                                val text = extractRunsText(queryItem.optJSONObject("suggestion")?.optJSONArray("runs"))
                                if (text.isNotBlank() && seenTitles.add(text.lowercase())) {
                                    results.add(
                                        SearchSuggestion(
                                            title = text,
                                            subtitle = "Search YouTube Music",
                                            type = "query"
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Fallback to Google YouTube suggestions API if InnerTube suggestions were empty
        if (results.isEmpty()) {
            val simple = getSearchSuggestions(trimmed)
            for (s in simple) {
                if (seenTitles.add(s.lowercase())) {
                    results.add(SearchSuggestion(title = s, subtitle = "Search YouTube Music", type = "query"))
                }
            }
        }

        results.take(16)
    }

    /**
     * Fetch YouTube Music real-time search suggestions (query strings).
     */
    suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val suggestions = mutableListOf<String>()

        // 1. Try YouTube Music InnerTube suggestions endpoint
        try {
            val req = JSONObject().apply {
                put("context", createBaseContext())
                put("input", trimmed)
            }
            val json = postJson("music/get_search_suggestions", req)
            if (json != null) {
                val contents = json.optJSONArray("contents")
                if (contents != null) {
                    for (c in 0 until contents.length()) {
                        val sec = contents.optJSONObject(c)?.optJSONObject("searchSuggestionsSectionRenderer") ?: continue
                        val items = sec.optJSONArray("contents") ?: continue
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i)?.optJSONObject("searchSuggestionRenderer")
                            val text = extractRunsText(item?.optJSONObject("suggestion")?.optJSONArray("runs"))
                            if (text.isNotBlank() && !suggestions.contains(text)) {
                                suggestions.add(text)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 2. Fallback to Google / YouTube complete API if InnerTube returns empty
        if (suggestions.isEmpty()) {
            try {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val url = URL("https://suggestqueries.google.com/complete/search?client=youtube&ds=yt&q=$encoded")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                if (conn.responseCode in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                    val jsonStart = raw.indexOf('(')
                    val jsonEnd = raw.lastIndexOf(')')
                    if (jsonStart != -1 && jsonEnd > jsonStart) {
                        val arr = JSONArray(raw.substring(jsonStart + 1, jsonEnd))
                        val list = arr.optJSONArray(1)
                        if (list != null) {
                            for (i in 0 until list.length()) {
                                val sug = list.optJSONArray(i)?.optString(0)
                                if (!sug.isNullOrBlank() && !suggestions.contains(sug)) {
                                    suggestions.add(sug)
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        suggestions.take(15)
    }

    /**
     * Fetch YouTube Music Home page sections (Quick Picks, Trending, Top Charts).
     */
    suspend fun getHomeSections(): List<EchoSection> = withContext(Dispatchers.IO) {
        val req = JSONObject().apply {
            put("context", createBaseContext())
            put("browseId", "FEmusic_home")
        }

        val json = postJson("browse", req) ?: return@withContext emptyList()
        parseBrowseSections(json)
    }

    /**
     * Fetch YouTube Music Explore page sections (New Releases, Moods & Genres, Trending).
     */
    suspend fun getExploreSections(): List<EchoSection> = withContext(Dispatchers.IO) {
        val req = JSONObject().apply {
            put("context", createBaseContext())
            put("browseId", "FEmusic_explore")
        }

        val json = postJson("browse", req) ?: return@withContext emptyList()
        parseBrowseSections(json)
    }

    /**
     * Parse carousel shelves from browse endpoint responses.
     */
    private fun parseBrowseSections(json: JSONObject): List<EchoSection> {
        val sections = mutableListOf<EchoSection>()
        try {
            val contentList = json.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")
                ?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: return emptyList()

            for (i in 0 until contentList.length()) {
                val secObj = contentList.optJSONObject(i) ?: continue
                val carousel = secObj.optJSONObject("musicCarouselShelfRenderer") ?: continue

                val header = carousel.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                val title = extractRunsText(header?.optJSONObject("title")?.optJSONArray("runs"))
                val strapline = extractRunsText(header?.optJSONObject("strapline")?.optJSONArray("runs"))

                if (title.isBlank()) continue

                val items = mutableListOf<FileItem>()
                val contents = carousel.optJSONArray("contents")
                if (contents != null) {
                    for (c in 0 until contents.length()) {
                        val itemObj = contents.optJSONObject(c) ?: continue

                        // Try musicTwoRowItemRenderer (Albums, Playlists, Artists, Charts)
                        val twoRow = itemObj.optJSONObject("musicTwoRowItemRenderer")
                        if (twoRow != null) {
                            val track = parseTwoRowItem(twoRow)
                            if (track != null) items.add(track)
                        }

                        // Try musicResponsiveListItemRenderer
                        val resp = itemObj.optJSONObject("musicResponsiveListItemRenderer")
                        if (resp != null) {
                            val track = parseResponsiveListItem(resp)
                            if (track != null) items.add(track)
                        }
                    }
                }

                if (items.isNotEmpty()) {
                    sections.add(
                        EchoSection(
                            title = title,
                            subtitle = strapline.ifBlank { null },
                            items = deduplicateTracks(items)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return sections
    }

    /**
     * Parse musicTwoRowItemRenderer (card tile with thumbnail, title, subtitle).
     */
    private fun parseTwoRowItem(item: JSONObject): FileItem? {
        try {
            val title = extractRunsText(item.optJSONObject("title")?.optJSONArray("runs"))
            if (title.isBlank()) return null

            val subtitle = extractRunsText(item.optJSONObject("subtitle")?.optJSONArray("runs"))
            val thumbnail = extractThumbnailUrl(item.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer"))

            var videoId: String? = null
            var playlistId: String? = null

            val nav = item.optJSONObject("navigationEndpoint")
            val watch = nav?.optJSONObject("watchEndpoint")
            if (watch != null) {
                videoId = watch.optString("videoId").takeIf { it.isNotEmpty() }
                playlistId = watch.optString("playlistId").takeIf { it.isNotEmpty() }
            }

            if (videoId == null) {
                val overlayPlay = item.optJSONObject("thumbnailRenderer")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                if (overlayPlay != null) {
                    videoId = overlayPlay.optString("videoId").takeIf { it.isNotEmpty() }
                    if (playlistId == null) {
                        playlistId = overlayPlay.optString("playlistId").takeIf { it.isNotEmpty() }
                    }
                }
            }

            val path = if (videoId != null) {
                "https://music.youtube.com/watch?v=$videoId"
            } else if (playlistId != null) {
                "https://music.youtube.com/playlist?list=$playlistId"
            } else {
                "https://music.youtube.com/search?q=" + URLEncoder.encode(title, "UTF-8")
            }
            val effectiveId = videoId ?: playlistId ?: ("tile_" + title.hashCode())

            return FileItem(
                id = effectiveId.hashCode().toLong(),
                uri = Uri.parse(path),
                name = title,
                path = path,
                size = 0L,
                dateModified = System.currentTimeMillis() / 1000,
                mimeType = "audio/youtube_echo",
                durationMs = 200000L,
                artist = subtitle.ifBlank { "YouTube Music" },
                album = "Echo Music",
                category = FileCategory.AUDIO,
                albumArtUrl = thumbnail
            )
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * Fetches radio / autoplay queue for a given videoId using the InnerTube `next` endpoint
     * matching Echo Music (iad1tya/Echo-Music) YouTubeQueue & RadioQueue.
     */
    suspend fun getRadioQueue(videoId: String, customPlaylistId: String? = null): List<FileItem> = withContext(Dispatchers.IO) {
        val effectivePlaylistId = customPlaylistId ?: "RDAMVM$videoId"
        val req = JSONObject().apply {
            put("context", createBaseContext())
            put("videoId", videoId)
            put("playlistId", effectivePlaylistId)
            put("isAudioOnly", true)
        }

        val json = postJson("next", req) ?: return@withContext emptyList()
        val queueTracks = mutableListOf<FileItem>()

        try {
            // Check continuationContents first, then standard tabbedRenderer path
            val playlistPanel = json.optJSONObject("continuationContents")
                ?.optJSONObject("playlistPanelContinuation")
                ?: json.optJSONObject("contents")
                    ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                    ?.optJSONObject("tabbedRenderer")
                    ?.optJSONObject("watchNextTabbedResultsRenderer")
                    ?.optJSONArray("tabs")
                    ?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicQueueRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("playlistPanelRenderer")

            val tabContents = playlistPanel?.optJSONArray("contents")

            if (tabContents != null) {
                for (i in 0 until tabContents.length()) {
                    val panel = tabContents.optJSONObject(i)?.optJSONObject("playlistPanelVideoRenderer") ?: continue
                    val title = extractRunsText(panel.optJSONObject("title")?.optJSONArray("runs"))
                    val artist = extractRunsText(panel.optJSONObject("shortBylineText")?.optJSONArray("runs"))
                    val vId = panel.optString("videoId")
                    if (title.isBlank() || vId.isBlank() || vId == videoId) continue

                    val lengthStr = extractRunsText(panel.optJSONObject("lengthText")?.optJSONArray("runs"))
                    val durMs = parseDurationStringToMs(lengthStr)

                    val thumbnail = extractThumbnailUrl(panel.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer"))
                    val path = "https://music.youtube.com/watch?v=$vId"

                    queueTracks.add(
                        FileItem(
                            id = vId.hashCode().toLong(),
                            uri = Uri.parse(path),
                            name = title,
                            path = path,
                            size = 0L,
                            dateModified = System.currentTimeMillis() / 1000,
                            mimeType = "audio/youtube_echo",
                            durationMs = if (durMs > 0L) durMs else 210000L,
                            artist = artist.ifBlank { "Radio" },
                            album = "Echo Radio",
                            category = FileCategory.AUDIO,
                            albumArtUrl = thumbnail
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        deduplicateTracks(queueTracks)
    }

    private fun extractRunsText(runs: JSONArray?): String {
        if (runs == null) return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            val text = runs.optJSONObject(i)?.optString("text") ?: ""
            sb.append(text)
        }
        return sb.toString().trim()
    }

    private fun extractThumbnailUrl(renderer: JSONObject?): String? {
        val thumbs = renderer?.optJSONObject("thumbnail")?.optJSONArray("thumbnails") ?: return null
        if (thumbs.length() == 0) return null
        // Pick largest thumbnail
        val rawUrl = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url") ?: return null
        // Upgrade resolution: replace =w60-h60 or =w120-h120 with high-res =w540-h540
        return upgradeThumbnailResolution(rawUrl)
    }

    fun upgradeThumbnailResolution(url: String): String {
        return url.replace(Regex("=w\\d+-h\\d+.*"), "=w540-h540-p-l90-rj")
            .replace(Regex("=s\\d+.*"), "=s600")
    }

    private fun parseDurationStringToMs(time: String): Long {
        val parts = time.trim().split(":")
        return try {
            when (parts.size) {
                2 -> (parts[0].toLong() * 60 + parts[1].toLong()) * 1000L
                3 -> (parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toLong()) * 1000L
                else -> 180000L
            }
        } catch (e: Exception) {
            180000L
        }
    }

    private fun deduplicateTracks(tracks: List<FileItem>): List<FileItem> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<FileItem>()
        for (track in tracks) {
            val key = (track.name.lowercase().trim() + "|" + (track.artist?.lowercase()?.trim() ?: ""))
            if (seen.add(key)) {
                result.add(track)
            }
        }
        return result
    }
}
