package com.clean.files.data.online.providers

import com.clean.files.data.model.FileItem
import com.clean.files.data.online.SearchSuggestion

/**
 * Intelligent helper for music queries, ranking, and deduplication.
 * Features:
 * - Understands Tamil/Tanglish/Bollywood movie and soundtrack queries (e.g. "Vikram", "Vikram movie songs", "Leo", "Jailer")
 * - Handles artist aliases and abbreviations (ARR -> A. R. Rahman, Ani -> Anirudh, U1 -> Yuvan Shankar Raja)
 * - Computes multi-factor relevance ranking (exact title, movie/soundtrack, artist match)
 * - Deduplicates tracks across providers while keeping track of in-app vs external playback availability
 */
object UnifiedSearchQueryHelper {

    // Common Indian cinema composer / singer abbreviations & aliases
    private val ARTIST_ALIASES = mapOf(
        "arr" to "A. R. Rahman",
        "ar rahman" to "A. R. Rahman",
        "a r rahman" to "A. R. Rahman",
        "ani" to "Anirudh Ravichander",
        "anirudh" to "Anirudh Ravichander",
        "u1" to "Yuvan Shankar Raja",
        "yuvan" to "Yuvan Shankar Raja",
        "harris" to "Harris Jayaraj",
        "harris jayaraj" to "Harris Jayaraj",
        "gvp" to "G. V. Prakash Kumar",
        "gv prakash" to "G. V. Prakash Kumar",
        "dsp" to "Devi Sri Prasad",
        "devi sri prasad" to "Devi Sri Prasad",
        "santhosh" to "Santhosh Narayanan",
        "sa na" to "Santhosh Narayanan",
        "ilayaraja" to "Ilaiyaraaja",
        "ilaiyaraaja" to "Ilaiyaraaja",
        "raja" to "Ilaiyaraaja",
        "spb" to "S. P. Balasubrahmanyam",
        "s p b" to "S. P. Balasubrahmanyam",
        "sid sriram" to "Sid Sriram",
        "arijit" to "Arijit Singh",
        "arijit singh" to "Arijit Singh",
        "shreya" to "Shreya Ghoshal",
        "shreya ghoshal" to "Shreya Ghoshal"
    )

    // Popular Tamil / Indian movie titles with typical soundtrack keywords
    private val POPULAR_MOVIE_SOUNDTRACKS = mapOf(
        "vikram" to listOf("Vikram Movie Songs", "Vikram Title Track", "Vikram BGM & Rolex Theme", "Vikram Soundtrack", "Porkanda Singam"),
        "leo" to listOf("Leo Movie Songs Tamil", "Leo Badass", "Leo Naa Ready", "Leo Soundtrack", "Ordinary Person"),
        "jailer" to listOf("Jailer Movie Songs", "Jailer Hukum", "Jailer Kaavaalaa", "Jailer Soundtrack", "Jailer BGM"),
        "master" to listOf("Master Movie Songs", "Master Vaathi Coming", "Master Soundtrack", "Master BGM"),
        "jawan" to listOf("Jawan Movie Songs", "Jawan Chaleya", "Jawan Zinda Banda", "Jawan Soundtrack"),
        "pushpa" to listOf("Pushpa 2 Movie Songs", "Pushpa Oo Antava", "Pushpa Srivalli", "Pushpa Soundtrack"),
        "animal" to listOf("Animal Movie Songs", "Animal Arjan Vailly", "Animal Soundtrack"),
        "kgf" to listOf("KGF Chapter 2 Songs", "KGF Toofan", "KGF BGM", "KGF Soundtrack"),
        "ponniyin selvan" to listOf("Ponniyin Selvan Songs", "PS1 Soundtrack", "Aga Naga", "Devaralan Aattam")
    )

    /**
     * Cleans query by extracting pure entity names, stripping generic suffixes like
     * "movie", "songs", "soundtrack", "ost", "album", "hits".
     */
    fun extractCoreQuery(query: String): String {
        val clean = query.trim().replace(
            Regex("(?i)\\b(movie|songs|song|film|soundtrack|ost|audio|album|hits|bgm|track|theme)\\b"),
            ""
        ).trim()
        return if (clean.length >= 2) clean else query.trim()
    }

    /**
     * Resolves expanded alias for composers (e.g. "ARR" -> "A. R. Rahman").
     */
    fun resolveArtistAlias(query: String): String? {
        val key = query.trim().lowercase()
        return ARTIST_ALIASES[key]
    }

    /**
     * Generates soundtrack & movie suggestions for queries matching known cinema titles or keywords.
     */
    fun getMovieAndSoundtrackSuggestions(query: String): List<SearchSuggestion> {
        val lower = query.trim().lowercase()
        val suggestions = mutableListOf<SearchSuggestion>()

        // Check if query matches a known movie
        for ((movieKey, soundTracks) in POPULAR_MOVIE_SOUNDTRACKS) {
            if (lower.contains(movieKey) || movieKey.contains(lower)) {
                for (trackTitle in soundTracks) {
                    if (suggestions.none { it.title.equals(trackTitle, ignoreCase = true) }) {
                        suggestions.add(
                            SearchSuggestion(
                                title = trackTitle,
                                subtitle = "Movie / Soundtrack",
                                type = "soundtrack"
                            )
                        )
                    }
                }
            }
        }

        // Check if query matches a composer alias
        val alias = resolveArtistAlias(lower)
        if (alias != null) {
            suggestions.add(SearchSuggestion("$alias Hits", "Artist • Top Songs", "artist"))
            suggestions.add(SearchSuggestion("$alias Tamil Melodies", "Soundtrack • Melodies", "soundtrack"))
            suggestions.add(SearchSuggestion("$alias BGM & Soundtracks", "Cinematic Scores & BGM", "soundtrack"))
        }

        // If query mentions BGM or Soundtrack explicitly
        if (lower.contains("bgm") || lower.contains("soundtrack") || lower.contains("ost")) {
            val core = extractCoreQuery(lower)
            suggestions.add(SearchSuggestion("$core Official BGM", "Original Score / BGM", "soundtrack"))
            suggestions.add(SearchSuggestion("$core Complete Soundtrack", "Full Movie Album OST", "soundtrack"))
        }

        return suggestions
    }

    /**
     * Computes relevance score for ranking search results against the user's query.
     * Higher score = better ranking.
     */
    fun computeRelevanceScore(track: FileItem, query: String): Int {
        var score = 0
        val q = query.trim().lowercase()
        val core = extractCoreQuery(query).lowercase()
        val name = track.name.lowercase()
        val artist = (track.artist ?: "").lowercase()
        val album = (track.album ?: "").lowercase()

        // 1. Exact Title Match
        if (name == q || name == core) {
            score += 120
        } else if (name.startsWith(q) || name.startsWith(core)) {
            score += 85
        } else if (name.contains(q) || name.contains(core)) {
            score += 60
        }

        // 2. Movie / Album Match
        if (album.isNotEmpty()) {
            if (album == q || album == core) {
                score += 90
            } else if (album.contains(q) || album.contains(core)) {
                score += 55
            }
        }

        // 3. Artist / Composer Match
        val alias = resolveArtistAlias(q) ?: resolveArtistAlias(core)
        if (artist.isNotEmpty()) {
            if (alias != null && artist.contains(alias.lowercase())) {
                score += 75
            } else if (artist.contains(q) || artist.contains(core)) {
                score += 50
            }
        }

        // 4. Soundtrack / BGM keywords
        if (q.contains("bgm") && (name.contains("bgm") || album.contains("bgm"))) {
            score += 40
        }
        if ((q.contains("soundtrack") || q.contains("ost")) && (name.contains("soundtrack") || album.contains("soundtrack") || name.contains("ost"))) {
            score += 40
        }
        if (q.contains("title track") && name.contains("title track")) {
            score += 45
        }

        // 5. In-app streaming bonus: favor tracks playable directly in-app
        if (track.mimeType != "video/youtube") {
            score += 10
        }

        // 6. Token matching: give small boosts for matching multiple words
        val tokens = q.split(" ").filter { it.length > 2 }
        for (token in tokens) {
            if (name.contains(token)) score += 8
            if (artist.contains(token)) score += 5
            if (album.contains(token)) score += 5
        }

        return score
    }

    /**
     * Normalizes a song title by removing clutter like "(Official Video)", "[4K]", "(From ...)", etc.
     */
    fun normalizeTitle(title: String): String {
        return title.replace(
            Regex("(?i)\\s*(\\((official\\s*(video|audio|music\\s*video|lyric\\s*video)?|from\\s*[^)]+|video\\s*song|4k|hd|remastered|full\\s*song|lyric\\s*video)\\)|\\[(official\\s*(video|audio)?|4k|hd|full\\s*audio|remastered)\\]|\\|\\s*.*)"),
            ""
        ).trim()
    }

    /**
     * Checks if a track matches the requested category filter.
     * Supported filters: "ALL", "SONGS", "MOVIES", "ALBUMS", "ARTISTS", "PLAYLISTS"
     */
    fun matchesFilter(track: FileItem, filter: String): Boolean {
        if (filter.equals("ALL", ignoreCase = true) || filter.isBlank()) return true
        val name = track.name.lowercase()
        val album = (track.album ?: "").lowercase()
        val artist = (track.artist ?: "").lowercase()

        return when (filter.uppercase()) {
            "MOVIES", "SOUNDTRACKS" -> {
                album.contains("movie") || album.contains("soundtrack") || album.contains("ost") ||
                        name.contains("movie") || name.contains("soundtrack") || name.contains("bgm") ||
                        name.contains("theme") || name.contains("ost") || (album.isNotBlank() && album != "music" && album != "singles")
            }
            "ALBUMS" -> {
                album.isNotBlank() && album != "music" && !album.contains("youtube")
            }
            "ARTISTS" -> {
                artist.isNotBlank() && artist != "unknown artist" && artist != "youtube"
            }
            "SONGS" -> {
                !name.contains("soundtrack") && !name.contains("bgm") && !name.contains("full album")
            }
            else -> true
        }
    }
}
