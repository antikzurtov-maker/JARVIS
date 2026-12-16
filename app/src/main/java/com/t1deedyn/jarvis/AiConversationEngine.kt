package com.t1deedyn.jarvis

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Optional OpenAI-compatible chat connector.
 * No request is sent until the user explicitly configures an endpoint and API key.
 */
class AiConversationEngine(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("jarvis_ai", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ALIAS = "jarvis_ai_key_v1"
        private const val PREF_ENDPOINT = "endpoint"
        private const val PREF_MODEL = "model"
        private const val PREF_SECRET = "secret"
        private const val DEFAULT_ENDPOINT = "https://api.openai.com/v1"
        private const val DEFAULT_MODEL = "gpt-4o-mini"
    }

    fun endpoint(): String = prefs.getString(PREF_ENDPOINT, DEFAULT_ENDPOINT) ?: DEFAULT_ENDPOINT
    fun model(): String = prefs.getString(PREF_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
    fun hasKey(): Boolean = !prefs.getString(PREF_SECRET, null).isNullOrBlank()
    fun isConfigured(): Boolean = hasKey() && endpoint().startsWith("https://") && model().isNotBlank()

    fun saveConfiguration(endpoint: String, model: String, apiKey: String) {
        val safeEndpoint = endpoint.trim().trimEnd('/')
        val safeModel = model.trim()
        require(safeEndpoint.startsWith("https://")) { "Адрес AI-сервиса должен начинаться с https://" }
        require(safeModel.isNotBlank()) { "Укажи название модели" }
        prefs.edit().putString(PREF_ENDPOINT, safeEndpoint).putString(PREF_MODEL, safeModel).apply()
        if (apiKey.isNotBlank()) prefs.edit().putString(PREF_SECRET, encrypt(apiKey.trim())).apply()
    }

    fun clearApiKey() {
        prefs.edit().remove(PREF_SECRET).apply()
    }

    fun reply(
        userText: String,
        memory: List<String>,
        history: List<Pair<String, String>>
    ): String {
        if (!isConfigured()) return "AI не подключён. Открой настройки ИИ и добавь адрес сервиса, модель и API-ключ."
        val apiKey = decrypt(prefs.getString(PREF_SECRET, null) ?: return "Не найден API-ключ.")
        val system = buildString {
            append("Ты J.A.R.V.I.S., персональный голосовой помощник. Отвечай по-русски, естественно, ясно и по делу. ")
            append("Не утверждай, что выполнил действие на телефоне, если приложение не подтвердило его. ")
            append("Если данных недостаточно, задай один короткий уточняющий вопрос. ")
            if (memory.isNotEmpty()) append("\nФакты, которые пользователь сохранил в локальной памяти: " + memory.takeLast(20).joinToString("; "))
        }
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.takeLast(8).forEach { (question, answer) ->
            messages.put(JSONObject().put("role", "user").put("content", question))
            messages.put(JSONObject().put("role", "assistant").put("content", answer))
        }
        messages.put(JSONObject().put("role", "user").put("content", userText))
        val body = JSONObject()
            .put("model", model())
            .put("messages", messages)
            .put("temperature", 0.7)
            .put("max_tokens", 500)
        val connection = (URL(endpoint().trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 25000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val detail = try { JSONObject(responseText).optJSONObject("error")?.optString("message").orEmpty() } catch (_: Exception) { "" }
                return if (detail.isNotBlank()) "AI-сервис вернул ошибку $status: ${detail.take(180)}"
                else "AI-сервис вернул ошибку $status. Проверь настройки подключения."
            }
            val root = JSONObject(responseText)
            val answer = root.getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content").trim()
            return answer.ifBlank { "AI-сервис прислал пустой ответ. Попробуй переформулировать запрос." }
        } finally {
            connection.disconnect()
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val packed = Base64.decode(value, Base64.NO_WRAP)
        require(packed.size > 12) { "Повреждён сохранённый API-ключ" }
        val iv = packed.copyOfRange(0, 12)
        val encrypted = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }
}
