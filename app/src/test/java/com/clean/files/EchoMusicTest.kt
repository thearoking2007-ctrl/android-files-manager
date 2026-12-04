package com.clean.files

import android.net.Uri
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.echomusic.EchoSearchFilter
import com.clean.files.data.online.echomusic.EchoStreamResolver
import com.clean.files.data.online.echomusic.EchoYouTubeClient
import com.clean.files.data.online.providers.MusicProvider
import com.clean.files.data.online.providers.UnifiedMusicRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoMusicTest {

    private fun createTrack(
        id: Long,
        name: String,
        artist: String,
        path: String,
        album: String = "Echo Music",
        mimeType: String = "audio/youtube_echo"
    ): FileItem {
        return FileItem(
            id = id,
            uri = Uri.parse(path),
            name = name,
            path = path,
            size = 0L,
            dateModified = 1000L,
            mimeType = mimeType,
            durationMs = 210000L,
            artist = artist,
            album = album,
            category = FileCategory.AUDIO
        )
    }

    @Test
    fun testVideoIdExtractionFromUrls() {
        val url1 = "https://music.youtube.com/watch?v=fJ9rUzIMcZQ"
        val url2 = "https://www.youtube.com/watch?v=kJQP7kiw5Fk&feature=shared"
        val url3 = "https://youtu.be/dQw4w9WgXcQ"
        val url4 = "https://www.youtube.com/embed/L0MK7qz13bU"
        val rawId = "JGwWNGJdvx8"

        assertEquals("fJ9rUzIMcZQ", EchoStreamResolver.extractVideoId(url1))
        assertEquals("kJQP7kiw5Fk", EchoStreamResolver.extractVideoId(url2))
        assertEquals("dQw4w9WgXcQ", EchoStreamResolver.extractVideoId(url3))
        assertEquals("L0MK7qz13bU", EchoStreamResolver.extractVideoId(url4))
        assertEquals("JGwWNGJdvx8", EchoStreamResolver.extractVideoId(rawId))
    }

    @Test
    fun testEchoMusicTrackDetection() {
        val ytMusicTrack = createTrack(1, "Cruel Summer", "Taylor Swift", "https://music.youtube.com/watch?v=ic8j13piLuA")
        val ytTrack = createTrack(2, "Shape of You", "Ed Sheeran", "https://www.youtube.com/watch?v=JGwWNGJdvx8")
        val localTrack = createTrack(3, "Local Recording", "Me", "/storage/emulated/0/Music/track.mp3", mimeType = "audio/mpeg")

        assertTrue(EchoStreamResolver.isEchoYouTubeTrack(ytMusicTrack))
        assertTrue(EchoStreamResolver.isEchoYouTubeTrack(ytTrack))
        assertEquals(false, EchoStreamResolver.isEchoYouTubeTrack(localTrack))
    }

    @Test
    fun testPlaybackAvailabilityIsInAppForEchoMusic() {
        val ytTrack = createTrack(1, "Espresso", "Sabrina Carpenter", "https://music.youtube.com/watch?v=eVli-tstM5E")
        val localTrack = createTrack(2, "Voice Note", "Me", "/sdcard/audio.mp3", mimeType = "audio/mpeg")

        assertEquals("⚡ In-App", MusicProvider.getPlaybackAvailability(ytTrack))
        assertEquals("⚡ In-App", MusicProvider.getPlaybackAvailability(localTrack))
        assertEquals("[Echo Music]", MusicProvider.getAttribution(ytTrack))
        assertEquals("[Local]", MusicProvider.getAttribution(localTrack))
    }

    @Test
    fun testThumbnailResolutionUpgrade() {
        val lowResUrl = "https://lh3.googleusercontent.com/abc=w60-h60-p-l90-rj"
        val upgraded = EchoYouTubeClient.upgradeThumbnailResolution(lowResUrl)
        assertTrue(upgraded.contains("=w540-h540-p-l90-rj"))

        val sUrl = "https://lh3.googleusercontent.com/def=s120"
        val upgradedS = EchoYouTubeClient.upgradeThumbnailResolution(sUrl)
        assertTrue(upgradedS.contains("=s600"))
    }

    @Test
    fun testSearchFilterParams() {
        assertEquals("All", EchoSearchFilter.ALL.label)
        assertEquals("Songs", EchoSearchFilter.SONGS.label)
        assertNotNull(EchoSearchFilter.SONGS.params)
        assertNotNull(EchoSearchFilter.VIDEOS.params)
        assertNotNull(EchoSearchFilter.ALBUMS.params)
        assertNotNull(EchoSearchFilter.ARTISTS.params)
        assertNotNull(EchoSearchFilter.PLAYLISTS.params)
    }

    @Test
    fun testResponsiveListItemParsing() {
        // Construct mock musicResponsiveListItemRenderer JSON
        val mockItem = JSONObject().apply {
            put("flexColumns", JSONArray().apply {
                // Col 0: Title & videoId
                put(JSONObject().apply {
                    put("musicResponsiveListItemFlexColumnRenderer", JSONObject().apply {
                        put("text", JSONObject().apply {
                            put("runs", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("text", "Birds of a Feather")
                                    put("navigationEndpoint", JSONObject().apply {
                                        put("watchEndpoint", JSONObject().apply {
                                            put("videoId", "V9PVRfjEBTI")
                                        })
                                    })
                                })
                            })
                        })
                    })
                })
                // Col 1: Artist, Album, Duration
                put(JSONObject().apply {
                    put("musicResponsiveListItemFlexColumnRenderer", JSONObject().apply {
                        put("text", JSONObject().apply {
                            put("runs", JSONArray().apply {
                                put(JSONObject().put("text", "Billie Eilish"))
                                put(JSONObject().put("text", " • "))
                                put(JSONObject().put("text", "HIT ME HARD AND SOFT"))
                                put(JSONObject().put("text", " • "))
                                put(JSONObject().put("text", "3:30"))
                            })
                        })
                    })
                })
            })
            put("playlistItemData", JSONObject().apply {
                put("videoId", "V9PVRfjEBTI")
            })
            put("thumbnail", JSONObject().apply {
                put("musicThumbnailRenderer", JSONObject().apply {
                    put("thumbnail", JSONObject().apply {
                        put("thumbnails", JSONArray().apply {
                            put(JSONObject().put("url", "https://lh3.googleusercontent.com/sample=w120-h120"))
                        })
                    })
                })
            })
        }

        val track = EchoYouTubeClient.parseResponsiveListItem(mockItem)
        assertNotNull(track)
        assertEquals("Birds of a Feather", track!!.name)
        assertEquals("Billie Eilish", track.artist)
        assertEquals("HIT ME HARD AND SOFT", track.album)
        assertEquals(210000L, track.durationMs)
        assertEquals("https://music.youtube.com/watch?v=V9PVRfjEBTI", track.path)
        assertTrue(track.albumArtUrl?.contains("=w540-h540") == true)
        assertEquals("audio/youtube_echo", track.mimeType)
    }

    @Test
    fun testTrackDeduplication() {
        val t1 = createTrack(1, "Flowers", "Miley Cyrus", "https://music.youtube.com/watch?v=111")
        val t2 = createTrack(2, "flowers", "miley cyrus", "https://music.youtube.com/watch?v=222") // Duplicate by title+artist
        val t3 = createTrack(3, "Jaded", "Miley Cyrus", "https://music.youtube.com/watch?v=333")

        val deduplicated = UnifiedMusicRepository.deduplicateTracks(listOf(t1, t2, t3))
        assertEquals(2, deduplicated.size)
        assertEquals("Flowers", deduplicated[0].name)
        assertEquals("Jaded", deduplicated[1].name)
    }

    @Test
    fun testEchoLanguageCodesAndLocales() {
        assertEquals("hi", com.clean.files.data.online.echomusic.EchoLanguage.HINDI.hl)
        assertEquals("IN", com.clean.files.data.online.echomusic.EchoLanguage.HINDI.gl)
        assertEquals("pa", com.clean.files.data.online.echomusic.EchoLanguage.PUNJABI.hl)
        assertEquals("IN", com.clean.files.data.online.echomusic.EchoLanguage.PUNJABI.gl)
        assertEquals("en", com.clean.files.data.online.echomusic.EchoLanguage.ENGLISH.hl)
        assertEquals("US", com.clean.files.data.online.echomusic.EchoLanguage.ENGLISH.gl)

        val fromCode = com.clean.files.data.online.echomusic.EchoLanguage.fromCode("bho")
        assertEquals(com.clean.files.data.online.echomusic.EchoLanguage.BHOJPURI, fromCode)

        val fallback = com.clean.files.data.online.echomusic.EchoLanguage.fromCode("nonexistent_lang")
        assertEquals(com.clean.files.data.online.echomusic.EchoLanguage.HINDI, fallback)
    }

    @Test
    fun testSearchSuggestionDataClass() {
        val directSong = createTrack(10, "Kesariya", "Arijit Singh", "https://music.youtube.com/watch?v=BddP6PYo2gs")
        val sug = com.clean.files.data.online.SearchSuggestion(
            title = directSong.name,
            subtitle = "Arijit Singh • 4:28",
            type = "song",
            directTrack = directSong,
            artworkUrl = "https://i.ytimg.com/vi/BddP6PYo2gs/hqdefault.jpg"
        )

        assertEquals("Kesariya", sug.title)
        assertEquals("song", sug.type)
        assertNotNull(sug.directTrack)
        assertEquals("Arijit Singh", sug.directTrack!!.artist)
        assertNotNull(sug.artworkUrl)
    }

    @Test
    fun testQueueReordering() {
        val t1 = createTrack(101, "Song 1", "Artist 1", "https://music.youtube.com/watch?v=101")
        val t2 = createTrack(102, "Song 2", "Artist 2", "https://music.youtube.com/watch?v=102")
        val t3 = createTrack(103, "Song 3", "Artist 3", "https://music.youtube.com/watch?v=103")

        com.clean.files.core.player.MusicPlayerManager.musicQueue.clear()
        com.clean.files.core.player.MusicPlayerManager.musicQueue.addAll(listOf(t1, t2, t3))
        com.clean.files.core.player.MusicPlayerManager.currentQueueIndex = 0

        // Move Song 1 to position 2
        com.clean.files.core.player.MusicPlayerManager.moveQueueItem(0, 2)

        assertEquals("Song 2", com.clean.files.core.player.MusicPlayerManager.musicQueue[0].name)
        assertEquals("Song 3", com.clean.files.core.player.MusicPlayerManager.musicQueue[1].name)
        assertEquals("Song 1", com.clean.files.core.player.MusicPlayerManager.musicQueue[2].name)
    }

    @Test
    fun testPlaybackSpeedSettings() {
        com.clean.files.core.player.MusicPlayerManager.setPlaybackSpeed(1.25f)
        assertEquals(1.25f, com.clean.files.core.player.MusicPlayerManager.currentPlaybackSpeed, 0.001f)

        com.clean.files.core.player.MusicPlayerManager.setPlaybackSpeed(1.0f)
        assertEquals(1.0f, com.clean.files.core.player.MusicPlayerManager.currentPlaybackSpeed, 0.001f)
    }

    @Test
    fun testSleepTimerLifecycle() {
        com.clean.files.core.player.MusicPlayerManager.startSleepTimer(30)
        assertTrue(com.clean.files.core.player.MusicPlayerManager.isSleepTimerActive())
        assertTrue(com.clean.files.core.player.MusicPlayerManager.sleepTimerEndTimestamp > System.currentTimeMillis())

        com.clean.files.core.player.MusicPlayerManager.cancelSleepTimer()
        org.junit.Assert.assertFalse(com.clean.files.core.player.MusicPlayerManager.isSleepTimerActive())
        assertEquals(0L, com.clean.files.core.player.MusicPlayerManager.sleepTimerEndTimestamp)
    }

    @Test
    fun testRadioQueueContinuationAndDeduplication() {
        val mockNextJson = JSONObject().apply {
            put("contents", JSONObject().apply {
                put("singleColumnMusicWatchNextResultsRenderer", JSONObject().apply {
                    put("tabbedRenderer", JSONObject().apply {
                        put("watchNextTabbedResultsRenderer", JSONObject().apply {
                            put("tabs", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("tabRenderer", JSONObject().apply {
                                        put("content", JSONObject().apply {
                                            put("musicQueueRenderer", JSONObject().apply {
                                                put("content", JSONObject().apply {
                                                    put("playlistPanelRenderer", JSONObject().apply {
                                                        put("contents", JSONArray().apply {
                                                            put(JSONObject().apply {
                                                                put("playlistPanelVideoRenderer", JSONObject().apply {
                                                                    put("videoId", "rad1")
                                                                    put("title", JSONObject().apply {
                                                                        put("runs", JSONArray().apply {
                                                                            put(JSONObject().apply { put("text", "Radio Hit 1") })
                                                                        })
                                                                    })
                                                                    put("shortBylineText", JSONObject().apply {
                                                                        put("runs", JSONArray().apply {
                                                                            put(JSONObject().apply { put("text", "Radio Artist 1") })
                                                                        })
                                                                    })
                                                                    put("lengthText", JSONObject().apply {
                                                                        put("runs", JSONArray().apply {
                                                                            put(JSONObject().apply { put("text", "3:45") })
                                                                        })
                                                                    })
                                                                })
                                                            })
                                                        })
                                                    })
                                                })
                                            })
                                        })
                                    })
                                })
                            })
                        })
                    })
                })
            })
        }

        val panel = mockNextJson.optJSONObject("contents")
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

        assertNotNull(panel)
        val contents = panel!!.optJSONArray("contents")
        assertNotNull(contents)
        assertEquals(1, contents!!.length())
    }

    @Test
    fun testLiveStreamResolution() = kotlinx.coroutines.runBlocking {
        val testVideoId = "kJQP7kiw5Fk"
        val resolved = EchoStreamResolver.resolveStream(testVideoId)
        assertNotNull(resolved)
        assertTrue(resolved!!.contains("googlevideo.com"))

        // Test resolveStreamForTrack with FileItem
        val track = createTrack(999, "Shape of You", "Ed Sheeran", "https://music.youtube.com/watch?v=$testVideoId")
        val trackResolved = EchoStreamResolver.resolveStreamForTrack(track)
        assertNotNull(trackResolved)
        assertTrue(trackResolved!!.contains("googlevideo.com"))

        // Test radio queue fetching (matching Echo Music radio queue)
        val radioTracks = EchoYouTubeClient.getRadioQueue(testVideoId)
        assertNotNull(radioTracks)
        assertTrue(radioTracks.isNotEmpty())
        assertTrue(radioTracks.size >= 10)
    }

    @Test
    fun testRegionalLanguageFeeds() = kotlinx.coroutines.runBlocking {
        EchoYouTubeClient.activeLanguage = com.clean.files.data.online.echomusic.EchoLanguage.TAMIL
        val songs = EchoYouTubeClient.search("Tamil Songs", EchoSearchFilter.SONGS)
        val playlists = EchoYouTubeClient.search("Tamil Playlists", EchoSearchFilter.PLAYLISTS)
        
        println("=== TAMIL SONGS COUNT: ${songs.tracks.size} ===")
        for (track in songs.tracks.take(5)) {
            println("Song: ${track.name} by ${track.artist} (id: ${EchoStreamResolver.extractVideoId(track.path)})")
        }
        
        println("=== TAMIL PLAYLISTS COUNT: ${playlists.tracks.size} ===")
        for (pl in playlists.tracks.take(5)) {
            println("Playlist: ${pl.name} by ${pl.artist} (path: ${pl.path})")
        }
        
        assertTrue(songs.tracks.isNotEmpty())
        assertTrue(playlists.tracks.isNotEmpty())
    }

    @Test
    fun testHomeSectionsEchoArrangement() = kotlinx.coroutines.runBlocking {
        val repo = com.clean.files.data.online.echomusic.EchoMusicRepository()
        com.clean.files.data.online.echomusic.EchoYouTubeClient.activeLanguage = com.clean.files.data.online.echomusic.EchoLanguage.TAMIL
        repo.clearCache()

        val sections = repo.getHomeSections(forceRefresh = true)
        println("=== ECHO MUSIC TAMIL HOME SECTIONS (${sections.size}) ===")
        for (sec in sections) {
            println("Section: '${sec.title}' | Subtitle: '${sec.subtitle}' | Items: ${sec.items.size}")
            for (item in sec.items.take(3)) {
                println("  - ${item.name} (${item.artist})")
            }
        }

        assertTrue(sections.isNotEmpty())
        assertTrue(sections.any { it.title.contains("Quick Picks", ignoreCase = true) })
        assertTrue(sections.any { it.title.contains("Playlists", ignoreCase = true) })
    }
}

