package com.t1deedyn.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Owns the local notes and conversation history.
 * Data remains in the app's private SharedPreferences file.
 */
class JarvisMemoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("jarvis_settings", Context.MODE_PRIVATE)

    fun loadNotes(): MutableList<String> {
        return try {
            val array = JSONArray(prefs.getString(MEMORY_KEY, "[]") ?: "[]")
            MutableList(array.length()) { index -> array.optString(index) }
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveNotes(notes: List<String>) {
        val array = JSONArray()
        notes.asSequence()
            .map { it.trim().take(MAX_NOTE_LENGTH) }
            .filter { it.isNotBlank() }
            .takeLast(MAX_NOTES)
            .forEach(array::put)
        prefs.edit().putString(MEMORY_KEY, array.toString()).apply()
    }

    fun loadHistory(limit: Int = DEFAULT_CONTEXT_SIZE): List<Pair<String, String>> {
        return try {
            val array = JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]")
            val start = (array.length() - limit.coerceAtLeast(0)).coerceAtLeast(0)
            (start until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val user = item.optString("user")
                val assistant = item.optString("assistant")
                if (user.isBlank() || assistant.isBlank()) null else user to assistant
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun appendHistory(user: String, assistant: String) {
        val old = try {
            JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        old.put(
            JSONObject()
                .put("user", user.take(MAX_USER_TEXT))
                .put("assistant", assistant.take(MAX_ASSISTANT_TEXT))
                .put("time", System.currentTimeMillis())
        )
        val trimmed = JSONArray()
        val start = (old.length() - MAX_HISTORY_ENTRIES).coerceAtLeast(0)
        for (index in start until old.length()) {
            old.optJSONObject(index)?.let(trimmed::put)
        }
        prefs.edit().putString(HISTORY_KEY, trimmed.toString()).apply()
    }

    fun clearHistory() {
        prefs.edit().remove(HISTORY_KEY).apply()
    }

    companion object {
        private const val MEMORY_KEY = "memory_v2"
        private const val HISTORY_KEY = "conversation_history"
        private const val MAX_NOTES = 500
        private const val MAX_NOTE_LENGTH = 500
        private const val MAX_HISTORY_ENTRIES = 30
        private const val MAX_USER_TEXT = 300
        private const val MAX_ASSISTANT_TEXT = 500
        private const val DEFAULT_CONTEXT_SIZE = 8
    }
}
