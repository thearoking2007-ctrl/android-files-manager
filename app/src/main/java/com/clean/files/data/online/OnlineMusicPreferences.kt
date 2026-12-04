package com.clean.files.data.online

import android.content.Context
import android.content.SharedPreferences
import com.clean.files.data.online.echomusic.EchoLanguage

/**
 * Manages user preferences for Echo Music streaming:
 * - Selected language preference (Hindi, English, Punjabi, Tamil, Telugu, etc.)
 * - Prioritized / most recently chosen vibes and categories
 */
object OnlineMusicPreferences {

    private const val PREFS_NAME = "online_music_prefs"
    private const val KEY_LANGUAGE = "key_music_language"
    private const val KEY_RECENT_VIBES = "key_recent_vibes"

    val AVAILABLE_LANGUAGES: List<String> = EchoLanguage.values().map { it.displayName }

    val AVAILABLE_VIBES = listOf(
        "🔥 Today's Hits",
        "⚡ Quick Picks",
        "🧘 Chill & Relax",
        "💪 Workout",
        "🎯 Deep Focus",
        "🎉 Party",
        "💖 Romance",
        "🌙 Sleep",
        "🎸 Rock Hits",
        "🎧 Hip Hop",
        "🌟 Pop Beats",
        "🎼 Classical",
        "💃 Dance & EDM"
    )

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getLanguage(context: Context): String {
        return getPrefs(context).getString(KEY_LANGUAGE, EchoLanguage.HINDI.displayName) ?: EchoLanguage.HINDI.displayName
    }

    fun getEchoLanguage(context: Context): EchoLanguage {
        val code = getPrefs(context).getString(KEY_LANGUAGE, EchoLanguage.HINDI.displayName)
        return EchoLanguage.fromCode(code)
    }

    fun setLanguage(context: Context, language: String) {
        val echoLang = EchoLanguage.fromCode(language)
        getPrefs(context).edit().putString(KEY_LANGUAGE, echoLang.displayName).apply()
        com.clean.files.data.online.echomusic.EchoYouTubeClient.activeLanguage = echoLang
    }

    fun setEchoLanguage(context: Context, language: EchoLanguage) {
        getPrefs(context).edit().putString(KEY_LANGUAGE, language.displayName).apply()
        com.clean.files.data.online.echomusic.EchoYouTubeClient.activeLanguage = language
    }

    fun getPrioritizedVibes(context: Context): List<String> {
        val saved = getPrefs(context).getString(KEY_RECENT_VIBES, "") ?: ""
        if (saved.isEmpty()) return AVAILABLE_VIBES

        val list = saved.split(",").filter { it.isNotEmpty() }.toMutableList()
        for (vibe in AVAILABLE_VIBES) {
            if (!list.contains(vibe)) {
                list.add(vibe)
            }
        }
        return list
    }

    fun promoteVibeToFront(context: Context, vibe: String) {
        val current = getPrioritizedVibes(context).toMutableList()
        current.remove(vibe)
        current.add(0, vibe)
        getPrefs(context).edit().putString(KEY_RECENT_VIBES, current.joinToString(",")).apply()
    }
}
