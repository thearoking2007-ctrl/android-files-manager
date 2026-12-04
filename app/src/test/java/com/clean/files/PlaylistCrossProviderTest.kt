package com.clean.files

import android.net.Uri
import com.clean.files.core.player.PlaylistManager
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PlaylistCrossProviderTest {

    @Test
    fun testCrossProviderTrackSerialization() {
        val audiusTrack = FileItem(
            id = 101L,
            uri = Uri.parse("https://audius-discovery.audius.co/v1/tracks/101/stream"),
            name = "Starlight Journey",
            path = "https://audius-discovery.audius.co/v1/tracks/101/stream",
            size = 0L,
            dateModified = 1600000000L,
            mimeType = "audio/mpeg",
            durationMs = 210000L,
            artist = "Cosmic Sound",
            album = "Electronic",
            category = FileCategory.AUDIO,
            albumArtUrl = "https://audius-art.co/101.jpg"
        )

        val json = PlaylistManager.trackToJson(audiusTrack)
        assertNotNull(json)
        assertEquals("AUDIUS", json.optString("provider"))
        assertEquals("Starlight Journey", json.optString("name"))
        assertEquals("Cosmic Sound", json.optString("artist"))

        val parsed = PlaylistManager.parseTrackJson(json)
        assertNotNull(parsed)
        assertEquals(audiusTrack.id, parsed!!.id)
        assertEquals(audiusTrack.name, parsed.name)
        assertEquals(audiusTrack.path, parsed.path)
        assertEquals(audiusTrack.artist, parsed.artist)
        assertEquals(audiusTrack.albumArtUrl, parsed.albumArtUrl)
    }

    @Test
    fun testArchiveAndJamendoSerialization() {
        val archiveTrack = FileItem(
            id = 202L,
            uri = Uri.parse("https://archive.org/download/live1970/song.mp3"),
            name = "Live 1970 Show",
            path = "https://archive.org/download/live1970/song.mp3",
            size = 0L,
            dateModified = 1700000000L,
            mimeType = "audio/mpeg",
            durationMs = 340000L,
            artist = "Grateful Dead",
            album = "Archive Audio",
            category = FileCategory.AUDIO,
            albumArtUrl = "https://archive.org/services/img/live1970"
        )

        val json = PlaylistManager.trackToJson(archiveTrack)
        assertEquals("ARCHIVE", json.optString("provider"))

        val parsed = PlaylistManager.parseTrackJson(json)
        assertNotNull(parsed)
        assertEquals("Live 1970 Show", parsed!!.name)
        assertEquals("Grateful Dead", parsed.artist)
        assertEquals("https://archive.org/download/live1970/song.mp3", parsed.path)
    }
}
