package com.clean.files

import android.net.Uri
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.providers.MusicProvider
import com.clean.files.data.online.providers.UnifiedMusicRepository
import com.clean.files.data.online.providers.UnifiedSearchQueryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedSearchTest {

    private fun createTrack(
        id: Long,
        name: String,
        artist: String,
        path: String,
        album: String = "Album",
        mimeType: String = "audio/mpeg"
    ): FileItem {
        return FileItem(
            id = id,
            uri = Uri.parse(path),
            name = name,
            path = path,
            size = 0L,
            dateModified = 1000L,
            mimeType = mimeType,
            durationMs = 180000L,
            artist = artist,
            album = album,
            category = FileCategory.AUDIO
        )
    }

    @Test
    fun testProviderAttributionResolution() {
        val ytTrack = createTrack(1, "Vikram Title Track", "Sony Music", "https://music.youtube.com/watch?v=abc1234", mimeType = "audio/youtube_echo")
        val echoTrack = createTrack(2, "Birds of a Feather", "Billie Eilish", "https://www.youtube.com/watch?v=V9PVRfjEBTI")
        val localTrack = createTrack(3, "My Recording", "Me", "/storage/emulated/0/Music/track.mp3")

        assertEquals(MusicProvider.ECHO, MusicProvider.resolveProvider(ytTrack))
        assertEquals(MusicProvider.ECHO, MusicProvider.resolveProvider(echoTrack))
        assertEquals(MusicProvider.LOCAL, MusicProvider.resolveProvider(localTrack))

        assertEquals("[Echo Music]", MusicProvider.getAttribution(ytTrack))
        assertEquals("[Echo Music]", MusicProvider.getAttribution(echoTrack))
        assertEquals("[Local]", MusicProvider.getAttribution(localTrack))

        // In Echo Music, all online tracks are 100% playable in-app!
        assertEquals("⚡ In-App", MusicProvider.getPlaybackAvailability(ytTrack))
        assertEquals("⚡ In-App", MusicProvider.getPlaybackAvailability(echoTrack))
        assertEquals("⚡ In-App", MusicProvider.getPlaybackAvailability(localTrack))
    }

    @Test
    fun testTrackDeduplicationPrefersInAppStreaming() {
        val ytTrack = createTrack(1, "Summer Breeze (Official Video)", "Chill Beats", "https://music.youtube.com/watch?v=123")
        val echoTrack = createTrack(2, "Summer Breeze", "chill beats", "https://music.youtube.com/watch?v=456") // duplicate title + artist
        val distinctTrack = createTrack(3, "Winter Chill", "Chill Beats", "https://music.youtube.com/watch?v=789")

        val deduplicated = UnifiedMusicRepository.deduplicateTracks(listOf(ytTrack, echoTrack, distinctTrack))
        assertEquals(2, deduplicated.size)
        assertEquals("Summer Breeze (Official Video)", deduplicated[0].name)
        assertEquals("Winter Chill", deduplicated[1].name)
    }

    @Test
    fun testMovieAndSoundtrackQueries() {
        // Query: "Vikram"
        val vikramCore = UnifiedSearchQueryHelper.extractCoreQuery("Vikram movie songs")
        assertEquals("Vikram", vikramCore)

        val vikramOstCore = UnifiedSearchQueryHelper.extractCoreQuery("Vikram soundtrack")
        assertEquals("Vikram", vikramOstCore)

        val suggestions = UnifiedSearchQueryHelper.getMovieAndSoundtrackSuggestions("Vikram")
        assertTrue(suggestions.any { it.title.contains("Vikram Movie Songs", ignoreCase = true) })
        assertTrue(suggestions.any { it.title.contains("Vikram Title Track", ignoreCase = true) })
        assertTrue(suggestions.any { it.title.contains("Vikram BGM", ignoreCase = true) })

        // Query: "ARR hits"
        val alias = UnifiedSearchQueryHelper.resolveArtistAlias("arr")
        assertEquals("A. R. Rahman", alias)

        val arrSuggestions = UnifiedSearchQueryHelper.getMovieAndSoundtrackSuggestions("arr")
        assertTrue(arrSuggestions.any { it.title.contains("A. R. Rahman Hits", ignoreCase = true) })

        // Query: "Anirudh songs"
        val aniAlias = UnifiedSearchQueryHelper.resolveArtistAlias("ani")
        assertEquals("Anirudh Ravichander", aniAlias)
    }

    @Test
    fun testRelevanceScoringAndRanking() {
        val exactTrack = createTrack(1, "Vikram Title Track", "Anirudh Ravichander", "https://saavn.com/1", album = "Vikram")
        val movieTrack = createTrack(2, "Porkanda Singam", "Anirudh Ravichander", "https://saavn.com/2", album = "Vikram Movie Soundtrack")
        val unrelatedTrack = createTrack(3, "Random Acoustic Song", "Different Artist", "https://audius.co/3", album = "Acoustic Pop")

        val scoreExact = UnifiedSearchQueryHelper.computeRelevanceScore(exactTrack, "Vikram Title Track")
        val scoreMovie = UnifiedSearchQueryHelper.computeRelevanceScore(movieTrack, "Vikram Title Track")
        val scoreUnrelated = UnifiedSearchQueryHelper.computeRelevanceScore(unrelatedTrack, "Vikram Title Track")

        assertTrue("Exact match score ($scoreExact) must be higher than soundtrack ($scoreMovie)", scoreExact > scoreMovie)
        assertTrue("Soundtrack score ($scoreMovie) must be higher than unrelated ($scoreUnrelated)", scoreMovie > scoreUnrelated)
    }

    @Test
    fun testCategoryFilterMatching() {
        val movieTrack = createTrack(1, "Vikram Title Track", "Anirudh", "https://saavn.com/1", album = "Vikram Soundtrack")
        val popSong = createTrack(2, "Shape of You", "Ed Sheeran", "https://jamendo.com/2", album = "Singles")

        assertTrue(UnifiedSearchQueryHelper.matchesFilter(movieTrack, "MOVIES"))
        assertTrue(UnifiedSearchQueryHelper.matchesFilter(movieTrack, "ALBUMS"))
        assertTrue(UnifiedSearchQueryHelper.matchesFilter(movieTrack, "ALL"))

        assertTrue(UnifiedSearchQueryHelper.matchesFilter(popSong, "SONGS"))
        assertTrue(UnifiedSearchQueryHelper.matchesFilter(popSong, "ALL"))
    }
}
