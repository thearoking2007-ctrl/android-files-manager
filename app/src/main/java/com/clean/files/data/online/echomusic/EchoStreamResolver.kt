package com.clean.files.data.online.echomusic

import com.clean.files.data.model.FileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Direct Audio Stream Extractor for YouTube Music.
 *
 * Implements native in-app audio stream resolution matching EchoMusic (iad1tya/Echo-Music):
 * - Tier 1: InnerTube iOS Client player endpoint (extracts direct unthrottled GoogleVideo audio streams up to 160kbps Opus/AAC).
 * - Tier 2: TVHTML5 Embedded player fallback.
 * - Tier 3: Secondary streaming proxy fallback (Piped/Invidious API).
 * - Intelligent in-memory caching with TTL to eliminate repeated network calls.
 */
object EchoStreamResolver {

    data class ResolvedAudio(
        val url: String,
        val mimeType: String,
        val bitrate: Int,
        val expiresAtMs: Long
    )

    private val streamCache = ConcurrentHashMap<String, ResolvedAudio>()
    private const val CACHE_TTL_MS = 3 * 3600 * 1000L // 3 hours

    private val VIDEO_ID_PATTERN = Pattern.compile("(?:v=|/v/|youtu\\.be/|/embed/|/watch\\?v=|watch%3Fv%3D)([a-zA-Z0-9_-]{11})")

    /**
     * Extracts a YouTube videoId from a URL, path, or raw ID string.
     */
    fun extractVideoId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.length == 11 && !trimmed.contains("/") && !trimmed.contains("?")) {
            return trimmed
        }
        val matcher = VIDEO_ID_PATTERN.matcher(trimmed)
        if (matcher.find()) {
            return matcher.group(1)
        }
        // Fallback: check query parameter "v"
        if (trimmed.contains("v=")) {
            val vPart = trimmed.substringAfter("v=").substringBefore('&').substringBefore('?')
            if (vPart.length == 11) return vPart
        }
        return null
    }

    /**
     * Checks if a FileItem is an online YouTube track that needs stream extraction.
     */
    fun isEchoYouTubeTrack(track: FileItem): Boolean {
        val path = track.path.lowercase()
        val uri = track.uri.toString().lowercase()
        return path.contains("youtube.com") || path.contains("youtu.be") ||
                uri.contains("youtube.com") || uri.contains("youtu.be") ||
                track.mimeType == "audio/youtube_echo" || track.mimeType == "video/youtube"
    }

    fun clearCacheFor(videoId: String) {
        streamCache.remove(videoId)
    }

    /**
     * Resolves a direct playable audio stream URL for a FileItem.
     * If the video ID cannot be directly parsed from the track path/uri,
     * it automatically searches YouTube Music using the track name and artist.
     */
    suspend fun resolveStreamForTrack(track: FileItem, forceRefresh: Boolean = false): String? = withContext(Dispatchers.IO) {
        val raw = if (track.path.startsWith("http")) track.path else track.uri.toString()
        var videoId = extractVideoId(raw)

        if (videoId == null && track.name.isNotBlank()) {
            val query = "${track.name} ${track.artist ?: ""}".trim()
            try {
                val results = EchoYouTubeClient.search(query, EchoSearchFilter.SONGS)
                val found = results.tracks.firstOrNull { extractVideoId(it.path) != null }
                if (found != null) {
                    videoId = extractVideoId(found.path)
                    if (videoId != null) {
                        if (track.albumArtUrl.isNullOrEmpty() && !found.albumArtUrl.isNullOrEmpty()) {
                            track.albumArtUrl = found.albumArtUrl
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        if (videoId != null) {
            resolveStream(videoId, forceRefresh)
        } else {
            null
        }
    }

    /**
     * Resolves a direct playable audio stream URL for the given track or videoId.
     */
    suspend fun resolveStream(videoIdOrUrl: String, forceRefresh: Boolean = false): String? = withContext(Dispatchers.IO) {
        val videoId = extractVideoId(videoIdOrUrl) ?: return@withContext null

        // Check cache unless forceRefresh
        if (!forceRefresh) {
            val cached = streamCache[videoId]
            if (cached != null && System.currentTimeMillis() < cached.expiresAtMs) {
                return@withContext cached.url
            }
        } else {
            streamCache.remove(videoId)
        }

        // Tier 1: InnerTube iOS Client (Measured 100% 206 unthrottled audio stream, instant resolution)
        val iosStream = fetchInnerTubeIosAudio(videoId)
        if (iosStream != null) {
            streamCache[videoId] = iosStream
            return@withContext iosStream.url
        }

        // Tier 2: InnerTube ANDROID_VR 1.65.10
        val vrStream = fetchInnerTubeAndroidVrAudio(videoId)
        if (vrStream != null) {
            streamCache[videoId] = vrStream
            return@withContext vrStream.url
        }

        // Tier 3: InnerTube VISIONOS 0.1
        val visionStream = fetchInnerTubeVisionOsAudio(videoId)
        if (visionStream != null) {
            streamCache[videoId] = visionStream
            return@withContext visionStream.url
        }

        // Tier 4: InnerTube TVHTML5
        val tvStream = fetchInnerTubeTvHtml5Audio(videoId)
        if (tvStream != null) {
            streamCache[videoId] = tvStream
            return@withContext tvStream.url
        }

        // Tier 5: Public Piped API instance fallback
        val pipedStream = fetchPipedAudio(videoId)
        if (pipedStream != null) {
            streamCache[videoId] = pipedStream
            return@withContext pipedStream.url
        }

        // Tier 6: Public Invidious API instance fallback
        val invidiousStream = fetchInvidiousAudio(videoId)
        if (invidiousStream != null) {
            streamCache[videoId] = invidiousStream
            return@withContext invidiousStream.url
        }

        null
    }

    /**
     * Tier 1: InnerTube ANDROID_VR 1.65.10 Client Player Endpoint
     * Matches Echo Music (iad1tya/Echo-Music) ANDROID_VR_1_65_10 client pin.
     * Serves 100% direct unthrottled googlevideo audio streams (itag 251 Opus / itag 140 AAC)
     * without bot-gating or signature deciphering.
     */
    private fun fetchInnerTubeAndroidVrAudio(videoId: String): ResolvedAudio? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://www.youtube.com/youtubei/v1/player")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                doInput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip")
                setRequestProperty("X-YouTube-Client-Name", "28")
                setRequestProperty("X-YouTube-Client-Version", "1.65.10")
            }

            val clientObj = JSONObject().apply {
                put("clientName", "ANDROID_VR")
                put("clientVersion", "1.65.10")
                put("osName", "Android")
                put("osVersion", "12L")
                put("deviceMake", "Oculus")
                put("deviceModel", "Quest 3")
                put("androidSdkVersion", "32")
                put("gl", "US")
                put("hl", "en")
            }
            val requestBody = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("videoId", videoId)
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(requestBody.toString())
                writer.flush()
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                val json = JSONObject(responseText)
                val status = json.optJSONObject("playabilityStatus")?.optString("status")
                if (status == "OK") {
                    val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
                    if (formats != null) {
                        return selectBestAudioFormat(formats)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            conn?.disconnect()
        }
        return null
    }

    /**
     * Tier 2: InnerTube VISIONOS 0.1 Client Player Endpoint
     * Matches Echo Music VISIONOS client pin. Only client measured to serve complete
     * whole-file unthrottled streams with 100% 206 status across entire playback.
     */
    private fun fetchInnerTubeVisionOsAudio(videoId: String): ResolvedAudio? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://www.youtube.com/youtubei/v1/player")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                doInput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15")
                setRequestProperty("X-YouTube-Client-Name", "101")
                setRequestProperty("X-YouTube-Client-Version", "0.1")
            }

            val clientObj = JSONObject().apply {
                put("clientName", "VISIONOS")
                put("clientVersion", "0.1")
                put("osName", "visionOS")
                put("osVersion", "1.3.21O771")
                put("deviceMake", "Apple")
                put("deviceModel", "RealityDevice14,1")
                put("gl", "US")
                put("hl", "en")
            }
            val requestBody = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("videoId", videoId)
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(requestBody.toString())
                writer.flush()
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                val json = JSONObject(responseText)
                val status = json.optJSONObject("playabilityStatus")?.optString("status")
                if (status == "OK") {
                    val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
                    if (formats != null) {
                        return selectBestAudioFormat(formats)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            conn?.disconnect()
        }
        return null
    }

    /**
     * Tier 3: TVHTML5 Client Player Endpoint
     */
    private fun fetchInnerTubeTvHtml5Audio(videoId: String): ResolvedAudio? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://www.youtube.com/youtubei/v1/player")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 12000
                doOutput = true
                doInput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (SMART-TV; Linux; Tizen 4.0.0.2) AppleWebkit/605.1.15 (KHTML, like Gecko) SamsungBrowser/9.2 TV Safari/605.1.15")
                setRequestProperty("X-YouTube-Client-Name", "7")
                setRequestProperty("X-YouTube-Client-Version", "7.20260213.00.00")
            }

            val clientObj = JSONObject().apply {
                put("clientName", "TVHTML5")
                put("clientVersion", "7.20260213.00.00")
                put("gl", "US")
                put("hl", "en")
            }
            val requestBody = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("videoId", videoId)
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(requestBody.toString())
                writer.flush()
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                val json = JSONObject(responseText)
                val status = json.optJSONObject("playabilityStatus")?.optString("status")
                if (status == "OK") {
                    val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
                    if (formats != null) {
                        return selectBestAudioFormat(formats)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            conn?.disconnect()
        }
        return null
    }

    /**
     * Tier 4: InnerTube iOS Client Player Endpoint (Legacy fallback)
     */
    private fun fetchInnerTubeIosAudio(videoId: String): ResolvedAudio? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://www.youtube.com/youtubei/v1/player")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 12000
                doOutput = true
                doInput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "com.google.ios.youtube/21.03.1 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)")
            }

            val clientObj = JSONObject().apply {
                put("clientName", "IOS")
                put("clientVersion", "21.03.1")
                put("deviceMake", "Apple")
                put("deviceModel", "iPhone16,2")
                put("osName", "iOS")
                put("osVersion", "18.2.22C152")
                put("gl", "US")
                put("hl", "en")
            }
            val requestBody = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
                put("videoId", videoId)
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(requestBody.toString())
                writer.flush()
            }

            if (conn.responseCode in 200..299) {
                val responseText = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                val json = JSONObject(responseText)
                val status = json.optJSONObject("playabilityStatus")?.optString("status")
                if (status == "OK") {
                    val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
                    if (formats != null) {
                        return selectBestAudioFormat(formats)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            conn?.disconnect()
        }
        return null
    }

    /**
     * Tier 5: Secondary public Piped API fallback
     */
    private fun fetchPipedAudio(videoId: String): ResolvedAudio? {
        val instances = listOf(
            "https://pipedapi.drgns.space",
            "https://api.piped.privacydev.net",
            "https://piped-api.lunar.icu",
            "https://pipedapi.kavin.rocks"
        )
        for (instance in instances) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("$instance/streams/$videoId")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                }
                if (conn.responseCode in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                    val json = JSONObject(raw)
                    val audioStreams = json.optJSONArray("audioStreams")
                    if (audioStreams != null && audioStreams.length() > 0) {
                        var bestUrl: String? = null
                        var bestBitrate = 0
                        var bestMime = "audio/mp4"

                        for (i in 0 until audioStreams.length()) {
                            val stream = audioStreams.optJSONObject(i) ?: continue
                            val sUrl = stream.optString("url")
                            val bitrate = stream.optInt("bitrate", 0)
                            val mime = stream.optString("mimeType", "audio/mp4")
                            if (sUrl.isNotBlank() && bitrate > bestBitrate) {
                                bestBitrate = bitrate
                                bestUrl = sUrl
                                bestMime = mime
                            }
                        }

                        if (bestUrl != null) {
                            return ResolvedAudio(
                                url = bestUrl,
                                mimeType = bestMime,
                                bitrate = bestBitrate,
                                expiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                // Try next instance
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    /**
     * Tier 6: Public Invidious API instance fallback
     */
    private fun fetchInvidiousAudio(videoId: String): ResolvedAudio? {
        val instances = listOf(
            "https://inv.tux.pizza",
            "https://invidious.nerdvpn.de",
            "https://yewtu.be"
        )
        for (instance in instances) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("$instance/api/v1/videos/$videoId")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                }
                if (conn.responseCode in 200..299) {
                    val raw = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
                    val json = JSONObject(raw)
                    val formats = json.optJSONArray("adaptiveFormats")
                    if (formats != null && formats.length() > 0) {
                        return selectBestAudioFormat(formats)
                    }
                }
            } catch (e: Exception) {
                // Try next instance
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    /**
     * Finds the audio format with the highest bitrate that has a direct `url`.
     */
    private fun selectBestAudioFormat(formats: org.json.JSONArray): ResolvedAudio? {
        var bestUrl: String? = null
        var bestMime = "audio/mp4"
        var bestBitrate = 0

        for (i in 0 until formats.length()) {
            val format = formats.optJSONObject(i) ?: continue
            val mimeType = format.optString("mimeType")
            if (mimeType.startsWith("audio/")) {
                val url = format.optString("url")
                val bitrate = format.optInt("bitrate", 0)
                if (url.isNotEmpty() && bitrate > bestBitrate) {
                    bestBitrate = bitrate
                    bestUrl = url
                    bestMime = mimeType
                }
            }
        }

        if (bestUrl != null) {
            return ResolvedAudio(
                url = bestUrl,
                mimeType = bestMime,
                bitrate = bestBitrate,
                expiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
            )
        }
        return null
    }
}
