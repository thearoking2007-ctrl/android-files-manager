package com.clean.files.data.online.echomusic

/**
 * Supported regional and international languages matching EchoMusic (iad1tya/Echo-Music).
 *
 * Each language defines:
 * - code: Unique identifier
 * - displayName: English display name
 * - nativeName: Native language script name
 * - hl: InnerTube host language parameter
 * - gl: InnerTube geolocation / country parameter
 * - flagEmoji: Visual country / language flag
 */
enum class EchoLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val hl: String,
    val gl: String,
    val flagEmoji: String
) {
    ALL("all", "All Regions", "Global", "en", "IN", "🌐"),
    HINDI("hi", "Hindi", "हिंदी", "hi", "IN", "🇮🇳"),
    ENGLISH("en", "English", "English", "en", "US", "🇺🇸"),
    PUNJABI("pa", "Punjabi", "ਪੰਜਾਬੀ", "pa", "IN", "🇮🇳"),
    TELUGU("te", "Telugu", "తెలుగు", "te", "IN", "🇮🇳"),
    TAMIL("ta", "Tamil", "தமிழ்", "ta", "IN", "🇮🇳"),
    BHOJPURI("bho", "Bhojpuri", "भोजपुरी", "bho", "IN", "🇮🇳"),
    HARYANVI("hr", "Haryanvi", "हरियाणवी", "hi", "IN", "🇮🇳"),
    BENGALI("bn", "Bengali", "বাংলা", "bn", "IN", "🇮🇳"),
    MARATHI("mr", "Marathi", "मराठी", "mr", "IN", "🇮🇳"),
    GUJARATI("gu", "Gujarati", "ગુજરાતી", "gu", "IN", "🇮🇳"),
    MALAYALAM("ml", "Malayalam", "മലയാളം", "ml", "IN", "🇮🇳"),
    KANNADA("kn", "Kannada", "ಕನ್ನಡ", "kn", "IN", "🇮🇳"),
    URDU("ur", "Urdu", "اردو", "ur", "IN", "🇮🇳"),
    SPANISH("es", "Spanish", "Español", "es", "ES", "🇪🇸"),
    KOREAN("ko", "Korean", "한국어", "ko", "KR", "🇰🇷");

    val fullLabel: String
        get() = "$flagEmoji $displayName ($nativeName)"

    val searchHitsQuery: String
        get() = when (this) {
            ALL -> "Global Top Hits"
            HINDI -> "Top Hindi Songs"
            ENGLISH -> "Today's Top Hits"
            TAMIL -> "Top Tamil Songs"
            TELUGU -> "Top Telugu Songs"
            PUNJABI -> "Top Punjabi Songs"
            BHOJPURI -> "Top Bhojpuri Songs"
            HARYANVI -> "Top Haryanvi Songs"
            BENGALI -> "Top Bengali Songs"
            MARATHI -> "Top Marathi Songs"
            GUJARATI -> "Top Gujarati Songs"
            MALAYALAM -> "Top Malayalam Songs"
            KANNADA -> "Top Kannada Songs"
            URDU -> "Top Urdu Songs"
            SPANISH -> "Top Latin Hits"
            KOREAN -> "K-Pop Top Hits"
        }

    val searchPlaylistsQuery: String
        get() = when (this) {
            ALL -> "Top Global Playlists"
            HINDI -> "Hindi Hit Playlists"
            ENGLISH -> "Top English Playlists"
            TAMIL -> "Tamil Hit Playlists"
            TELUGU -> "Telugu Hit Playlists"
            PUNJABI -> "Punjabi Hit Playlists"
            BHOJPURI -> "Bhojpuri Hit Playlists"
            HARYANVI -> "Haryanvi Hit Playlists"
            BENGALI -> "Bengali Hit Playlists"
            MARATHI -> "Marathi Hit Playlists"
            GUJARATI -> "Gujarati Hit Playlists"
            MALAYALAM -> "Malayalam Hit Playlists"
            KANNADA -> "Kannada Hit Playlists"
            URDU -> "Urdu Hit Playlists"
            SPANISH -> "Latin Music Playlists"
            KOREAN -> "K-Pop Playlists"
        }

    val searchNewReleasesQuery: String
        get() = when (this) {
            ALL -> "New Releases"
            ENGLISH -> "New Music Releases"
            else -> "New $displayName Songs"
        }

    val topArtists: List<String>
        get() = when (this) {
            TAMIL -> listOf("Anirudh Ravichander", "A.R. Rahman", "Yuvan Shankar Raja", "Sid Sriram", "Harris Jayaraj", "Santhosh Narayanan")
            HINDI -> listOf("Arijit Singh", "Shreya Ghoshal", "Pritam", "Anuv Jain", "Sachin-Jigar", "Jubin Nautiyal")
            TELUGU -> listOf("Anirudh", "Thaman S", "Devi Sri Prasad", "Sid Sriram", "Ram Miriyala")
            PUNJABI -> listOf("Shubh", "Diljit Dosanjh", "Sidhu Moose Wala", "Karan Aujla", "AP Dhillon")
            ENGLISH -> listOf("The Weeknd", "Taylor Swift", "Drake", "Billie Eilish", "Bruno Mars", "Coldplay")
            BHOJPURI -> listOf("Pawan Singh", "Khesari Lal Yadav", "Shilpi Raj", "Arvind Akela Kallu")
            MALAYALAM -> listOf("Sushin Shyam", "Hesham Abdul Wahab", "Jassie Gift", "K. S. Chithra")
            KANNADA -> listOf("B. Ajaneesh Loknath", "Ravi Basrur", "Vijay Prakash", "Sanjith Hegde")
            BENGALI -> listOf("Arijit Singh", "Shreya Ghoshal", "Anupam Roy", "Jeet Gannguli")
            MARATHI -> listOf("Ajay-Atul", "Swapnil Bandodkar", "Adarsh Shinde")
            GUJARATI -> listOf("Kinjal Dave", "Geeta Rabari", "Jignesh Kaviraj")
            URDU -> listOf("Atif Aslam", "Rahat Fateh Ali Khan", "Ali Zafar")
            SPANISH -> listOf("Bad Bunny", "Rosalía", "J Balvin", "Shakira")
            KOREAN -> listOf("BTS", "BLACKPINK", "NewJeans", "Stray Kids")
            ALL -> listOf("Arijit Singh", "Taylor Swift", "The Weeknd", "Anirudh", "Shubh", "Diljit Dosanjh")
            HARYANVI -> listOf("Masoom Sharma", "Renuka Panwar", "Gulzaar Chhaniwala")
        }

    companion object {
        fun fromCode(code: String?): EchoLanguage {
            if (code.isNullOrBlank()) return HINDI
            return values().firstOrNull {
                it.code.equals(code, ignoreCase = true) ||
                        it.displayName.equals(code, ignoreCase = true) ||
                        it.name.equals(code, ignoreCase = true)
            } ?: HINDI
        }
    }
}
