package com.clean.files.data.online

import android.content.Context
import org.json.JSONArray

/**
 * Persists and manages user search history for the Music Player.
 * Supports up to 20 recent queries, deduplication, removal of individual items,
 * and clearing entire search history.
 */
object SearchHistoryManager {

    private const val PREFS_NAME = "music_search_history_prefs"
    private const val KEY_HISTORY = "key_recent_searches"
    private const val MAX_HISTORY_SIZE = 20

    fun getRecentSearches(context: Context): List<SearchSuggestion> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        val list = mutableListOf<SearchSuggestion>()
        try {
            val jsonArray = JSONArray(jsonStr)
            for (i in 0 until jsonArray.length()) {
                val query = jsonArray.optString(i, "").trim()
                if (query.isNotEmpty() && list.none { it.title.equals(query, ignoreCase = true) }) {
                    list.add(
                        SearchSuggestion(
                            title = query,
                            subtitle = "Recent Search",
                            type = "recent"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun addQuery(context: Context, query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentList = getRecentSearches(context).map { it.title }.toMutableList()

        // Remove if already exists (to move to front)
        currentList.removeAll { it.equals(trimmed, ignoreCase = true) }
        currentList.add(0, trimmed)

        if (currentList.size > MAX_HISTORY_SIZE) {
            currentList.removeAt(currentList.lastIndex)
        }

        val jsonArray = JSONArray()
        for (item in currentList) {
            jsonArray.put(item)
        }
        prefs.edit().putString(KEY_HISTORY, jsonArray.toString()).apply()
    }

    fun removeQuery(context: Context, query: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentList = getRecentSearches(context).map { it.title }.toMutableList()
        currentList.removeAll { it.equals(query.trim(), ignoreCase = true) }

        val jsonArray = JSONArray()
        for (item in currentList) {
            jsonArray.put(item)
        }
        prefs.edit().putString(KEY_HISTORY, jsonArray.toString()).apply()
    }

    fun clearHistory(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_HISTORY).apply()
    }
}
