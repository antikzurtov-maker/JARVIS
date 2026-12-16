package com.t1deedyn.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var dashboard: JarvisDashboardView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingWakePermission = false
    private val prefs by lazy { getSharedPreferences("jarvis_settings", MODE_PRIVATE) }

    companion object {
        private const val REQUEST_AUDIO = 410
        private const val REQUEST_SPEECH = 411
        private const val REQUEST_NOTIFICATIONS = 412
        private const val MEMORY_KEY = "memory_v2"
        private const val HISTORY_KEY = "conversation_history"
        private const val VOICE_KEY = "voice_name"
        private const val PITCH_KEY = "voice_pitch"
        private const val RATE_KEY = "voice_rate"
        const val EXTRA_WAKE_TEXT = "com.t1deedyn.jarvis.WAKE_TEXT"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(5, 9, 18)
        window.navigationBarColor = android.graphics.Color.rgb(5, 9, 18)
        dashboard = JarvisDashboardView(this) { onDashboardAction(it) }
        setContentView(dashboard)
        tts = TextToSpeech(this, this)
        dashboard.setStatus("СИСТЕМА ГОТОВА", "Нажми на реактор и произнеси команду")
        handleWakeIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    private fun handleWakeIntent(source: Intent?) {
        val wakeText = source?.getStringExtra(EXTRA_WAKE_TEXT) ?: return
        stopService(Intent(this, JarvisWakeService::class.java))
        val command = wakeText.replace(Regex("(?i)джарвис[, ]*"), "").trim()
        dashboard.setStatus("ДЖАРВИС АКТИВИРОВАН", "Слушаю вас")
        if (command.isNotBlank()) handleCommand(command)
        else {
            speak("Я слушаю.")
            dashboard.postDelayed({ if (!isFinishing) startVoiceInput() }, 500)
        }
        source.removeExtra(EXTRA_WAKE_TEXT)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("ru", "RU"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            applySavedVoiceSettings()
        }
    }

    private fun applySavedVoiceSettings() {
        val engine = tts ?: return
        engine.setPitch(prefs.getFloat(PITCH_KEY, 0.78f).coerceIn(0.5f, 1.5f))
        engine.setSpeechRate(prefs.getFloat(RATE_KEY, 0.88f).coerceIn(0.5f, 1.5f))
        prefs.getString(VOICE_KEY, null)?.let { name ->
            engine.voices?.firstOrNull { it.name == name }?.let { engine.voice = it }
        }
    }

    private fun onDashboardAction(action: JarvisDashboardView.Action) {
        when (action) {
            JarvisDashboardView.Action.MICROPHONE -> startVoiceInput()
            JarvisDashboardView.Action.YOUTUBE -> openApp("com.google.android.youtube", "https://www.youtube.com", "Открываю YouTube")
            JarvisDashboardView.Action.TELEGRAM -> openApp("org.telegram.messenger", "https://t.me", "Открываю Telegram")
            JarvisDashboardView.Action.VOICE_SETTINGS -> showVoiceSettings()
            JarvisDashboardView.Action.WAKE_TOGGLE -> showWakeSettings()
        }
    }

    private fun showWakeSettings() {
        val running = JarvisWakeService.isRunning
        val choices = arrayOf(if (running) "Выключить фоновое пробуждение" else "Включить фоновое пробуждение", "Как это работает")
        AlertDialog.Builder(this).setTitle("Слово пробуждения «Джарвис»")
            .setItems(choices) { _, which ->
                if (which == 0) {
                    if (running) {
                        stopService(Intent(this, JarvisWakeService::class.java))
                        dashboard.setStatus("ФОНОВОЕ ПРОБУЖДЕНИЕ ВЫКЛЮЧЕНО", "Микрофон освобождён")
                    } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        pendingWakePermission = true
                        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
                    } else {
                        startWakeService()
                    }
                } else {
                    AlertDialog.Builder(this).setTitle("Работа микрофона")
                        .setMessage("Пока включён сервис, Android показывает постоянное уведомление. Системный распознаватель речи ожидает слово «Джарвис». Энергосбережение и прошивка могут прерывать распознавание. Остановить сервис можно здесь или через уведомление.")
                        .setPositiveButton("Понятно", null).show()
                }
            }.setNegativeButton("Закрыть", null).show()
    }

    private fun startWakeService() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingWakePermission = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        try {
            startForegroundService(Intent(this, JarvisWakeService::class.java))
            dashboard.setStatus("ФОНОВОЕ ПРОБУЖДЕНИЕ ВКЛЮЧЕНО", "Скажи «Джарвис», чтобы вызвать помощника")
        } catch (e: Exception) {
            dashboard.setStatus("НЕ УДАЛОСЬ ЗАПУСТИТЬ", e.message ?: "Ограничение Android")
        }
    }

    private fun showVoiceSettings() {
        val engine = tts
        if (!ttsReady || engine == null) {
            dashboard.setStatus("ГОЛОС ЗАГРУЖАЕТСЯ", "Попробуй ещё раз через секунду")
            return
        }
        val voices = engine.voices?.filter { it.locale.language == "ru" }?.sortedBy { it.name } ?: emptyList()
        if (voices.isEmpty()) {
            dashboard.setStatus("НЕТ РУССКИХ ГОЛОСОВ", "Установи голосовые данные Android")
            return
        }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 4) }
        val profileSpinner = Spinner(this)
        val profiles = listOf("Роботизированный", "Низкий спокойный", "Нейтральный")
        profileSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, profiles)
        layout.addView(TextView(this).apply { text = "Профиль звучания" })
        layout.addView(profileSpinner)
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            voices.mapIndexed { i, v -> "Системный голос ${i + 1} • ${v.locale.displayName}" })
        layout.addView(TextView(this).apply { text = "Голосовой движок" })
        layout.addView(spinner)
        val selected = voices.indexOfFirst { it.name == prefs.getString(VOICE_KEY, null) }
        spinner.setSelection(selected.coerceAtLeast(0))
        val pitchLabel = TextView(this).apply { text = "Высота голоса" }
        val pitch = SeekBar(this).apply { max = 100; progress = ((prefs.getFloat(PITCH_KEY, 0.78f) - 0.5f) * 100).toInt().coerceIn(0, 100) }
        val rateLabel = TextView(this).apply { text = "Скорость речи" }
        val rate = SeekBar(this).apply { max = 100; progress = ((prefs.getFloat(RATE_KEY, 0.88f) - 0.5f) * 100).toInt().coerceIn(0, 100) }
        profileSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                val (p, r) = when (position) {
                    1 -> 0.62f to 0.82f
                    2 -> 1.0f to 1.0f
                    else -> 0.76f to 0.88f
                }
                pitch.progress = ((p - 0.5f) * 100).toInt().coerceIn(0, 100)
                rate.progress = ((r - 0.5f) * 100).toInt().coerceIn(0, 100)
                engine.setPitch(p); engine.setSpeechRate(r)
                prefs.edit().putFloat(PITCH_KEY, p).putFloat(RATE_KEY, r).apply()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        layout.addView(pitchLabel); layout.addView(pitch); layout.addView(rateLabel); layout.addView(rate)
        fun scaled(p: Int) = 0.5f + p / 100f
        pitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, p: Int, user: Boolean) {
                val v = scaled(p); pitchLabel.text = "Высота голоса: ${(v * 100).toInt()}%"; engine.setPitch(v); prefs.edit().putFloat(PITCH_KEY, v).apply()
            }
            override fun onStartTrackingTouch(b: SeekBar?) = Unit
            override fun onStopTrackingTouch(b: SeekBar?) = Unit
        })
        rate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, p: Int, user: Boolean) {
                val v = scaled(p); rateLabel.text = "Скорость речи: ${(v * 100).toInt()}%"; engine.setSpeechRate(v); prefs.edit().putFloat(RATE_KEY, v).apply()
            }
            override fun onStartTrackingTouch(b: SeekBar?) = Unit
            override fun onStopTrackingTouch(b: SeekBar?) = Unit
        })
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                voices.getOrNull(position)?.let { engine.voice = it; prefs.edit().putString(VOICE_KEY, it.name).apply() }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        AlertDialog.Builder(this).setTitle("Голос JARVIS")
            .setMessage("Выбирай из русских голосов, установленных в Android.")
            .setView(layout).setPositiveButton("Проверить") { _, _ -> speak("Система голосовой связи активна. Чем могу помочь?") }
            .setNegativeButton("Готово", null).show()
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            dashboard.setStatus("НУЖЕН ДОСТУП К МИКРОФОНУ", "Разреши запись аудио")
            return
        }
        val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Слушаю команду")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try { dashboard.setStatus("СЛУШАЮ", "Произнеси команду"); startActivityForResult(speech, REQUEST_SPEECH) }
        catch (_: ActivityNotFoundException) { dashboard.setStatus("РАСПОЗНАВАНИЕ НЕДОСТУПНО", "Нет системного сервиса речи") }
    }

    @Deprecated("System speech recognizer activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SPEECH) {
            if (resultCode == RESULT_OK) {
                val phrase = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
                if (phrase.isNotBlank()) handleCommand(phrase) else dashboard.setStatus("НЕ РАСПОЗНАНО", "Попробуй ещё раз")
            } else dashboard.setStatus("ОЖИДАНИЕ КОМАНДЫ", "Нажми на реактор, чтобы говорить")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        if (requestCode == REQUEST_AUDIO) {
            if (granted && pendingWakePermission) {
                pendingWakePermission = false
                startWakeService()
            } else if (granted) startVoiceInput()
            else {
                pendingWakePermission = false
                dashboard.setStatus("МИКРОФОН НЕ РАЗРЕШЁН", "Включи разрешение в настройках")
            }
        } else if (requestCode == REQUEST_NOTIFICATIONS) {
            pendingWakePermission = false
            if (granted) startWakeService()
            else dashboard.setStatus("НУЖНЫ УВЕДОМЛЕНИЯ", "Разреши уведомление для видимого контроля фонового микрофона")
        }
    }

    private fun loadMemory(): MutableList<String> {
        return try {
            val a = JSONArray(prefs.getString(MEMORY_KEY, "[]") ?: "[]")
            MutableList(a.length()) { i -> a.optString(i) }
        } catch (_: Exception) { mutableListOf() }
    }

    private fun saveMemory(items: List<String>) {
        val a = JSONArray()
        items.takeLast(500).forEach { a.put(it.take(500)) }
        prefs.edit().putString(MEMORY_KEY, a.toString()).apply()
    }

    private fun saveHistory(user: String, assistant: String) {
        val old = try { JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        old.put(JSONObject().put("user", user.take(300)).put("assistant", assistant.take(500)).put("time", System.currentTimeMillis()))
        val trimmed = JSONArray()
        for (i in (old.length() - 30).coerceAtLeast(0) until old.length()) trimmed.put(old.getJSONObject(i))
        prefs.edit().putString(HISTORY_KEY, trimmed.toString()).apply()
    }

    private fun handleCommand(raw: String) {
        val cleaned = raw.trim().trimEnd('.', '!', '?')
        val command = cleaned.lowercase(Locale("ru", "RU")).replace(Regex("[,!?]+"), " ").replace(Regex("\\s+"), " ")
        dashboard.setLastCommand(raw)
        val answer = when {
            command.startsWith("запомни ") || command.startsWith("сохрани в память ") -> {
                val fact = cleaned.substringAfter("запомни", cleaned.substringAfter("сохрани в память", "")).trimStart(' ', ',', ':')
                if (fact.isBlank()) "Скажи, что именно сохранить."
                else { val m = loadMemory(); m.add(fact); saveMemory(m); "Сохранил. В памяти ${m.size} записей." }
            }
            command.contains("что ты помнишь") || command.contains("покажи память") || command.contains("мои заметки") -> {
                val m = loadMemory()
                if (m.isEmpty()) "Память пока пуста." else "В памяти ${m.size} записей. Последние: " + m.takeLast(8).joinToString(". ")
            }
            command.contains("забудь всё") || command.contains("очисти память") -> { saveMemory(emptyList()); "Локальная память очищена." }
            command.contains("очисти историю") -> { prefs.edit().remove(HISTORY_KEY).apply(); "История диалога очищена." }
            listOf("youtube", "ютуб", "ютьюб", "видео", "ролик").any(command::contains) -> { openApp("com.google.android.youtube", "https://www.youtube.com", "Открываю YouTube"); return }
            listOf("telegram", "телеграм", "телеграмм", "тг", "сообщения").any(command::contains) -> { openApp("org.telegram.messenger", "https://t.me", "Открываю Telegram"); return }
            command.contains("время") || command.contains("сколько сейчас") -> "Сейчас ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())}."
            command.contains("привет") || command.contains("здравствуй") || command.contains("добрый день") -> "Здравствуйте. Джарвис к вашим услугам."
            command.contains("как дела") || command.contains("как ты") -> "Все системы работают штатно. Готов выполнить команду."
            command.contains("кто ты") || command.contains("представься") -> "Я JARVIS, голосовой помощник. Могу выполнять команды и хранить заметки."
            command.contains("что умеешь") || command.contains("твои функции") -> "Открываю приложения, сообщаю время, запоминаю факты и принимаю голосовые команды. Фоновое пробуждение включается отдельно."
            else -> {
                val related = loadMemory().filter { item ->
                    item.split(" ").any { word -> word.length > 3 && command.contains(word.lowercase(Locale("ru", "RU"))) }
                }.takeLast(3)
                if (related.isNotEmpty()) "Нашёл в памяти связанное: ${related.joinToString(". ")}. Уточни задачу."
                else "Я понял фразу: $cleaned, но пока не умею выполнить эту задачу. Скажи «открой YouTube», «открой Telegram», «который час» или «запомни …»."
            }
        }
        dashboard.setStatus("КОМАНДА ОБРАБОТАНА", answer)
        speak(answer)
        saveHistory(raw, answer)
    }

    private fun openApp(packageName: String, fallbackUrl: String, spoken: String) {
        try {
            val launch = packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(launch)
                dashboard.setStatus("КОМАНДА ВЫПОЛНЕНА", spoken); speak(spoken)
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
                dashboard.setStatus("ОТКРЫВАЮ ССЫЛКУ", "Приложение не найдено. Открываю веб-версию."); speak("Приложение не найдено. Открываю веб-версию.")
            }
        } catch (_: Exception) {
            dashboard.setStatus("НЕ УДАЛОСЬ ОТКРЫТЬ", "Проверь установку приложения")
            Toast.makeText(this, "Не удалось открыть приложение", Toast.LENGTH_SHORT).show()
        }
    }

    private fun speak(text: String) { if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply") }

    override fun onDestroy() {
        tts?.stop(); tts?.shutdown()
        super.onDestroy()
    }
}
