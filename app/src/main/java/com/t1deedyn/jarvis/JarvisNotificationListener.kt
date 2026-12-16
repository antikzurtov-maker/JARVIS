package com.t1deedyn.jarvis

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

class JarvisNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName !in setOf("com.whatsapp", "org.telegram.messenger", "org.thunderdog.challegram")) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val prefs = getSharedPreferences("jarvis_notifications", MODE_PRIVATE)
        val old = try { JSONArray(prefs.getString("items", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val item = JSONObject()
            .put("app", if (sbn.packageName == "com.whatsapp") "WhatsApp" else "Telegram")
            .put("title", title.take(100))
            .put("text", text.take(350))
            .put("time", System.currentTimeMillis())
        val next = JSONArray()
        next.put(item)
        for (i in (old.length() - 28).coerceAtLeast(0) until old.length()) {
            val previous = old.optJSONObject(i) ?: continue
            if (previous.optString("title") != title || previous.optString("text") != text) next.put(previous)
        }
        prefs.edit().putString("items", next.toString()).apply()
    }
}

object JarvisNotificationInbox {
    fun read(context: android.content.Context): List<String> {
        val prefs = context.getSharedPreferences("jarvis_notifications", android.content.Context.MODE_PRIVATE)
        val data = try { JSONArray(prefs.getString("items", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        return (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val app = item.optString("app")
            val title = item.optString("title")
            val body = item.optString("text")
            if (title.isBlank() && body.isBlank()) null else "$app. ${title.ifBlank { "Сообщение" }}: $body"
        }
    }

    fun clear(context: android.content.Context) {
        context.getSharedPreferences("jarvis_notifications", android.content.Context.MODE_PRIVATE)
            .edit().remove("items").apply()
    }
}
