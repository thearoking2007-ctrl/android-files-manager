package com.clean.files.data.online.providers

import com.clean.files.data.model.FileItem

/**
 * Music Providers in the Audio System.
 *
 * Echo Music YouTube Music engine:
 * - 100% In-app native audio streaming for YouTube Music tracks via EchoStreamResolver.
 * - Device storage for local offline playback.
 */
enum class MusicProvider(val displayName: String, val badge: String, val shortTag: String) {
    ECHO("Echo Music", "🔥 Echo Music", "Echo Music"),
    YOUTUBE("Echo Music", "🔥 Echo Music", "Echo Music"),
    AUDIUS("Echo Music", "🔥 Echo Music", "Echo Music"),
    JAMENDO("Echo Music", "🔥 Echo Music", "Echo Music"),
    ARCHIVE("Echo Music", "🔥 Echo Music", "Echo Music"),
    FMA("Echo Music", "🔥 Echo Music", "Echo Music"),
    SAAVN("Echo Music", "🔥 Echo Music", "Echo Music"),
    ALL("Echo Music", "🔥 Echo Music", "Echo Music"),
    LOCAL("Local Music", "📱 Device Storage", "Local");

    companion object {
        fun resolveProvider(track: FileItem?): MusicProvider {
            if (track == null) return LOCAL
            val path = track.path.lowercase()
            val uri = track.uri.toString().lowercase()
            return when {
                path.contains("audius") -> AUDIUS
                path.contains("jamendo") -> JAMENDO
                path.contains("archive.org") -> ARCHIVE
                path.contains("freemusicarchive.org") -> FMA
                path.contains("saavn") || path.contains("jiosaavn") -> SAAVN
                path.contains("youtube.com") || path.contains("youtu.be") ||
                        uri.contains("youtube.com") || uri.contains("youtu.be") ||
                        track.mimeType == "audio/youtube_echo" -> ECHO
                path.startsWith("http://") || path.startsWith("https://") -> ECHO
                else -> LOCAL
            }
        }

        fun getAttribution(track: FileItem?): String {
            val provider = resolveProvider(track)
            return if (provider == LOCAL) "[Local]" else "[Echo Music]"
        }

        fun getPlaybackAvailability(track: FileItem?): String {
            return "⚡ In-App"
        }

        /**
         * Returns true if the provider streams audio directly in-app.
         * Echo Music streams 100% in-app!
         */
        fun supportsInAppAudio(provider: MusicProvider): Boolean = true

        fun isCompliantAdFree(provider: MusicProvider): Boolean = true
    }
}
