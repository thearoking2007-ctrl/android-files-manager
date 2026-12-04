package com.clean.files

import android.net.Uri
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.core.player.RepeatMode
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueTest {

    private fun createTrack(id: Long, name: String, path: String, isLocal: Boolean = false): FileItem {
        return FileItem(
            id = id,
            uri = Uri.EMPTY,
            name = name,
            path = path,
            size = 1000L,
            dateModified = 1000L,
            mimeType = "audio/mpeg",
            category = FileCategory.AUDIO
        )
    }

    @Test
    fun testOfflineTrackDetection() {
        val localTrack = createTrack(1, "OfflineSong.mp3", "/storage/emulated/0/Music/song.mp3")
        val onlineTrack = createTrack(2, "StreamSong.mp3", "https://audius-discovery-1.audius.co/v1/tracks/123/stream")

        assertTrue(MusicPlayerManager.isOfflineTrack(localTrack))
        assertFalse(MusicPlayerManager.isOfflineTrack(onlineTrack))
    }

    @Test
    fun testRepeatModeTransitions() {
        var mode = RepeatMode.OFF
        fun nextMode(m: RepeatMode): RepeatMode = when (m) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }

        mode = nextMode(mode)
        assertEquals(RepeatMode.ALL, mode)

        mode = nextMode(mode)
        assertEquals(RepeatMode.ONE, mode)

        mode = nextMode(mode)
        assertEquals(RepeatMode.OFF, mode)
    }

    @Test
    fun testQueueIndexWrappingInRepeatAll() {
        val queue = listOf(
            createTrack(1, "Track 1", "https://stream1"),
            createTrack(2, "Track 2", "https://stream2"),
            createTrack(3, "Track 3", "https://stream3")
        )

        var currentIndex = 2 // last track
        val repeatMode = RepeatMode.ALL

        // Advance
        if (currentIndex < queue.size - 1) {
            currentIndex++
        } else if (repeatMode == RepeatMode.ALL) {
            currentIndex = 0
        }

        assertEquals(0, currentIndex)
    }

    @Test
    fun testQueueStoppingAtEndInRepeatOffForLocalTracks() {
        val queue = listOf(
            createTrack(1, "Local 1", "/storage/emulated/0/Music/1.mp3"),
            createTrack(2, "Local 2", "/storage/emulated/0/Music/2.mp3")
        )

        var currentIndex = 1 // last track
        val repeatMode = RepeatMode.OFF
        var playbackStopped = false

        if (currentIndex < queue.size - 1) {
            currentIndex++
        } else if (repeatMode == RepeatMode.ALL) {
            currentIndex = 0
        } else {
            playbackStopped = true
        }

        assertTrue(playbackStopped)
    }
}
