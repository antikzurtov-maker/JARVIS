package com.t1deedyn.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.ComponentName
import android.provider.Settings
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.net.ConnectivityManager
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.ArrayAdapter
import android.widget.EditText
import android.text.InputType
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
    private val backgroundWorker = Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var activeTimer: android.os.CountDownTimer? = null
    private val prefs by lazy { getSharedPreferences("jarvis_settings", MODE_PRIVATE) }
    private val aiEngine by lazy { AiConversationEngine(this) }

    companion object {
        private const val REQUEST_AUDIO = 410
        private const val REQUEST_SPEECH = 411
        private const val REQUEST_NOTIFICATIONS = 412
        private const val MEMORY_KEY = "memory_v2"
        private const val HISTORY_KEY = "conversation_history"
        private const val VOICE_KEY = "voice_name"
        private const val PITCH_KEY = "voice_pitch"
        private const val RATE_KEY = "voice_rate"
        private const val THEME_KEY = "accent_color"
        const val EXTRA_WAKE_TEXT = "com.t1deedyn.jarvis.WAKE_TEXT"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(5, 9, 18)
        window.navigationBarColor = android.graphics.Color.rgb(5, 9, 18)
        dashboard = JarvisDashboardView(this) { onDashboardAction(it) }
        dashboard.setAccentColor(prefs.getInt(THEME_KEY, android.graphics.Color.rgb(255, 65, 78)))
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
        engine.setPitch(prefs.getFloat(PITCH_KEY, 0.91f).coerceIn(0.65f, 1.25f))
        engine.setSpeechRate(prefs.getFloat(RATE_KEY, 0.94f).coerceIn(0.65f, 1.25f))
        prefs.getString(VOICE_KEY, null)?.let { name ->
            engine.voices?.firstOrNull { it.name == name }?.let { engine.voice = it }
        }
    }

    private fun onDashboardAction(action: JarvisDashboardView.Action) {
        when (action) {
            JarvisDashboardView.Action.MICROPHONE -> startVoiceInput()
            JarvisDashboardView.Action.APPS -> showInstalledApps()
            JarvisDashboardView.Action.WEATHER -> fetchWeather()
            JarvisDashboardView.Action.VOICE_SETTINGS -> showControlSettings()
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

    private fun showControlSettings() {
        val choices = arrayOf("Подключить AI", "Уведомления WhatsApp / Telegram", "Настроить голос", "Цвет интерфейса", "Информация о J.A.R.V.I.S.")
        AlertDialog.Builder(this).setTitle("Панель управления")
            .setItems(choices) { _, index ->
                when (index) {
                    0 -> showAiSettings()
                    1 -> showNotificationAccessSettings()
                    2 -> showVoiceSettings()
                    3 -> showThemeSettings()
                    4 -> AlertDialog.Builder(this).setTitle("J.A.R.V.I.S. 2.0")
                        .setMessage("Персональный голосовой помощник. Часть функций работает локально, AI-диалог и интеграции подключаются отдельными модулями.")
                        .setPositiveButton("Закрыть", null).show()
                }
            }.setNegativeButton("Отмена", null).show()
    }



    private fun hasNotificationAccess(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        return enabled.split(":").any { ComponentName.unflattenFromString(it)?.packageName == packageName }
    }

    private fun showNotificationAccessSettings() {
        if (hasNotificationAccess()) {
            showRecentNotifications()
            return
        }
        AlertDialog.Builder(this).setTitle("Доступ к уведомлениям")
            .setMessage("Android откроет системные настройки. Разрешение позволит J.A.R.V.I.S. читать только новые уведомления WhatsApp и Telegram, которые отображаются в шторке. История переписок напрямую не открывается. Доступ можно отключить в любой момент.")
            .setPositiveButton("Открыть настройки") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                catch (_: Exception) { speak("Не удалось открыть настройки уведомлений.") }
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun showRecentNotifications() {
        val items = JarvisNotificationInbox.read(this)
        if (items.isEmpty()) {
            val message = "Новых сохранённых уведомлений WhatsApp или Telegram пока нет."
            dashboard.setStatus("ВХОДЯЩИЕ УВЕДОМЛЕНИЯ", message)
            speak(message)
            return
        }
        val message = items.take(5).joinToString(". ")
        dashboard.setStatus("ПОСЛЕДНИЕ УВЕДОМЛЕНИЯ", message)
        speak(message)
        saveHistory("Прочитай уведомления", message)
    }

    private fun showAiSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 4)
        }
        fun field(label: String, value: String, hint: String, secret: Boolean = false): EditText {
            layout.addView(TextView(this).apply { text = label; textSize = 13f })
            return EditText(this).apply {
                setSingleLine(true)
                setText(value)
                this.hint = hint
                inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                layout.addView(this)
            }
        }
        val endpoint = field("Адрес API", aiEngine.endpoint(), "https://api.openai.com/v1")
        val model = field("Модель", aiEngine.model(), "Название модели")
        val key = field("API-ключ", "", if (aiEngine.hasKey()) "Ключ уже сохранён. Введи новый для замены." else "Вставь свой API-ключ", true)
        layout.addView(TextView(this).apply {
            text = "Ключ хранится в зашифрованном виде через Android Keystore. При отправке запроса выбранный AI-сервис получит текст команды и последние сообщения контекста. Без сохранённого ключа запросы не отправляются."
            textSize = 12f
        })
        AlertDialog.Builder(this).setTitle("Подключение AI")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                try {
                    aiEngine.saveConfiguration(endpoint.text.toString(), model.text.toString(), key.text.toString())
                    dashboard.setStatus("AI НАСТРОЕН", "Свободный диалог будет обрабатываться AI-сервисом")
                    speak("Подключение AI сохранено.")
                } catch (error: Exception) {
                    Toast.makeText(this, error.message ?: "Проверь настройки AI", Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton("Удалить ключ") { _, _ ->
                aiEngine.clearApiKey()
                dashboard.setStatus("API-КЛЮЧ УДАЛЁН", "Внешние AI-запросы отключены")
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun loadRecentHistory(): List<Pair<String, String>> {
        return try {
            val data = JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]")
            (0 until data.length()).mapNotNull { index ->
                val item = data.optJSONObject(index) ?: return@mapNotNull null
                val question = item.optString("user")
                val answer = item.optString("assistant")
                if (question.isBlank() || answer.isBlank()) null else question to answer
            }.takeLast(8)
        } catch (_: Exception) { emptyList() }
    }

    private fun askAi(question: String) {
        dashboard.setStatus("J.A.R.V.I.S. ДУМАЕТ", "Обрабатываю запрос через подключённый AI")
        backgroundWorker.execute {
            val result = try {
                aiEngine.reply(question, loadMemory(), loadRecentHistory())
            } catch (error: Exception) {
                "Не удалось связаться с AI-сервисом. Проверь интернет, адрес API и настройки модели."
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                dashboard.setStatus("ОТВЕТ J.A.R.V.I.S.", result)
                speak(result)
                saveHistory(question, result)
            }
        }
    }

    private fun showThemeSettings() {
        val names = arrayOf("Красный (по умолчанию)", "Голубой", "Фиолетовый", "Изумрудный", "Золотой")
        val colors = intArrayOf(
            android.graphics.Color.rgb(255, 65, 78),
            android.graphics.Color.rgb(78, 220, 255),
            android.graphics.Color.rgb(174, 112, 255),
            android.graphics.Color.rgb(72, 220, 155),
            android.graphics.Color.rgb(255, 190, 75)
        )
        val current = prefs.getInt(THEME_KEY, colors[0])
        val selected = colors.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("Цвет интерфейса")
            .setSingleChoiceItems(names, selected) { dialog, which ->
                val color = colors[which]
                prefs.edit().putInt(THEME_KEY, color).apply()
                dashboard.setAccentColor(color)
                dashboard.setStatus("ТЕМА ОБНОВЛЕНА", names[which])
                dialog.dismiss()
            }.setNegativeButton("Готово", null).show()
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
        val profiles = listOf("Кинематографичный", "Низкий спокойный", "Естественный")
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
                    1 -> 0.82f to 0.88f
                    2 -> 1.0f to 1.0f
                    else -> 0.91f to 0.94f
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
        if (command.contains("покажи приложения") || command.contains("открой список приложений")) { showInstalledApps(); return }
        if (command.contains("прочитай уведомления") || command.contains("прочитай сообщения") || command.contains("есть сообщения") || command.contains("новые сообщения")) { showNotificationAccessSettings(); return }
        if (command.contains("очисти уведомления")) {
            JarvisNotificationInbox.clear(this)
            speak("Локально сохранённые уведомления очищены.")
            dashboard.setStatus("УВЕДОМЛЕНИЯ ОЧИЩЕНЫ", "Локальная копия удалена")
            return
        }
        if (handleMusicRequest(cleaned, command)) return
        if (handleNavigationRequest(cleaned, command)) return
        if (command == "настройки" || command.contains("настройки ии") || command.contains("подключи ии") || command.contains("подключить ии") || command.contains("цвет интерфейса") || command.contains("измени цвет") || command.contains("сменить тему")) { showControlSettings(); return }
        if (handleDynamicOpen(cleaned, command)) return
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
            command.contains("какая сегодня дата") || command.contains("какое сегодня число") || command == "дата" -> "Сегодня ${SimpleDateFormat("d MMMM yyyy", Locale("ru", "RU")).format(Date())}."
            command.contains("таймер") -> { startTimerCommand(command); return }
            command.contains("будильник") -> { openAlarm(); return }
            command.contains("посчитай") || command.contains("сколько будет") || command.contains("вычисли") -> {
                val expression = cleaned.substringAfter("посчитай", cleaned.substringAfter("сколько будет", cleaned.substringAfter("вычисли", "")))
                    .replace("умножить на", "*").replace("разделить на", "/").replace("плюс", "+").replace("минус", "-").replace(",", ".").trim()
                val value = calculate(expression)
                if (value == null) "Не смог разобрать пример. Например: посчитай 25 умножить на 4."
                else "Получается " + value.toString() + "."
            }
            command.contains("погода") || command.contains("прогноз") -> { fetchWeather(); return }
            command.contains("время") || command.contains("который час") || command.contains("сколько сейчас") -> "Сейчас ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())}."
            command.contains("привет") || command.contains("здравствуй") || command.contains("добрый день") -> "Здравствуйте. Джарвис к вашим услугам."
            command.contains("как дела") || command.contains("как ты") -> "Все системы работают штатно. Готов выполнить команду."
            command.contains("кто ты") || command.contains("представься") -> "Я JARVIS, голосовой помощник. Могу выполнять команды и хранить заметки."
            command.contains("что умеешь") || command.contains("твои функции") -> "Открываю приложения, сообщаю время, запоминаю факты и принимаю голосовые команды. Фоновое пробуждение включается отдельно."
            else -> {
                if (aiEngine.isConfigured()) {
                    askAi(raw)
                    return
                }
                val related = loadMemory().filter { item ->
                    item.split(" ").any { word -> word.length > 3 && command.contains(word.lowercase(Locale("ru", "RU"))) }
                }.takeLast(3)
                if (related.isNotEmpty()) "Нашёл в памяти связанное: ${related.joinToString(". ")}. Уточни задачу."
                else "Свободный AI-диалог пока не подключён. Скажи «настройки ИИ», чтобы добавить адрес сервиса и API-ключ."
            }
        }
        dashboard.setStatus("КОМАНДА ОБРАБОТАНА", answer)
        speak(answer)
        saveHistory(raw, answer)
    }


    private fun handleNavigationRequest(cleaned: String, command: String): Boolean {
        val prefixes = listOf("проложи маршрут до ", "построй маршрут до ", "навигация до ", "как добраться до ")
        val prefix = prefixes.firstOrNull { command.startsWith(it) } ?: return false
        val destination = cleaned.drop(prefix.length).trim()
        if (destination.isBlank()) {
            speak("Назови место назначения.")
            return true
        }
        val navigation = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(destination)))
        val mapsWeb = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(destination)))
        try {
            if (navigation.resolveActivity(packageManager) != null) startActivity(navigation)
            else startActivity(mapsWeb)
            val message = "Открываю маршрут до $destination."
            dashboard.setStatus("НАВИГАЦИЯ", message)
            speak(message)
        } catch (_: Exception) {
            speak("Не удалось открыть карты. Проверь, установлено ли приложение навигации.")
        }
        return true
    }

    private fun handleMusicRequest(cleaned: String, command: String): Boolean {
        val prefixes = listOf("включи песню ", "поставь песню ", "найди песню ", "включи трек ", "найди трек ", "включи исполнителя ", "найди исполнителя ")
        val prefix = prefixes.firstOrNull { command.startsWith(it) }
        val genericMusic = command == "включи музыку" || command == "поставь музыку"
        if (prefix == null && !genericMusic) return false
        val query = if (prefix == null) "" else cleaned.drop(prefix.length).trim()
        if (prefix != null && query.isBlank()) {
            speak("Назови исполнителя или песню.")
            return true
        }
        val target = if (query.isBlank()) "музыка" else query
        val uri = Uri.parse("https://music.youtube.com/search?q=" + Uri.encode(target))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            val message = if (query.isBlank()) "Открываю музыкальный сервис." else "Ищу: $query."
            dashboard.setStatus("ПОИСК МУЗЫКИ", message)
            speak(message)
        } catch (_: Exception) {
            speak("Не удалось открыть музыкальный сервис.")
        }
        return true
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



    private data class AppEntry(val label: String, val packageName: String)

    @Suppress("DEPRECATION")
    private fun installedApps(): List<AppEntry> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0).mapNotNull { item ->
            val info = item.activityInfo ?: return@mapNotNull null
            if (info.packageName == packageName) return@mapNotNull null
            AppEntry(item.loadLabel(packageManager).toString(), info.packageName)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    private fun normalized(value: String): String = value.lowercase(Locale("ru", "RU"))
        .replace("ё", "е").replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun handleDynamicOpen(cleaned: String, command: String): Boolean {
        val prefixes = listOf("открой приложение ", "запусти приложение ", "открой ", "запусти ", "включи ")
        val prefix = prefixes.firstOrNull { command.startsWith(it) } ?: return false
        val wanted = command.removePrefix(prefix).trim()
        if (wanted.isBlank()) { speak("Какое приложение открыть?"); return true }
        val apps = installedApps()
        val found = apps.firstOrNull { normalized(it.label) == wanted }
            ?: apps.firstOrNull { normalized(it.label).contains(wanted) }
            ?: apps.firstOrNull { wanted.contains(normalized(it.label)) && normalized(it.label).length > 2 }
        if (found == null) {
            val msg = "Не нашёл приложение " + wanted + ". Скажи «покажи приложения», чтобы увидеть список."
            dashboard.setStatus("ПРИЛОЖЕНИЕ НЕ НАЙДЕНО", msg); speak(msg); return true
        }
        try {
            val launch = packageManager.getLaunchIntentForPackage(found.packageName)
            if (launch == null) throw ActivityNotFoundException()
            startActivity(launch)
            val msg = "Открываю " + found.label + "."
            dashboard.setStatus("КОМАНДА ВЫПОЛНЕНА", msg); speak(msg); saveHistory(cleaned, msg)
        } catch (_: Exception) {
            speak("Не получилось открыть " + found.label + ".")
        }
        return true
    }

    private fun showInstalledApps() {
        val apps = installedApps()
        if (apps.isEmpty()) { speak("Не удалось получить список приложений."); return }
        AlertDialog.Builder(this).setTitle("Приложения на телефоне")
            .setItems(apps.map { it.label }.toTypedArray()) { _, index ->
                try {
                    startActivity(packageManager.getLaunchIntentForPackage(apps[index].packageName))
                    speak("Открываю " + apps[index].label + ".")
                } catch (_: Exception) { speak("Не удалось открыть приложение.") }
            }.setNegativeButton("Закрыть", null).show()
    }

    private fun fetchWeather() {
        dashboard.setStatus("ПОЛУЧАЮ ПРОГНОЗ", "Проверяю погоду в Сухуме")
        speak("Сейчас проверю погоду в Сухуме.")
        backgroundWorker.execute {
            try {
                val endpoint = URL("https://api.open-meteo.com/v1/forecast?latitude=43.0015&longitude=41.0234&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto")
                val connection = endpoint.openConnection() as HttpURLConnection
                connection.connectTimeout = 9000
                connection.readTimeout = 9000
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val root = JSONObject(body)
                val now = root.getJSONObject("current")
                val day = root.getJSONObject("daily")
                val temp = now.getDouble("temperature_2m").toInt()
                val feels = now.getDouble("apparent_temperature").toInt()
                val wind = now.getDouble("wind_speed_10m").toInt()
                val code = now.getInt("weather_code")
                val high = day.getJSONArray("temperature_2m_max").optDouble(0).toInt()
                val low = day.getJSONArray("temperature_2m_min").optDouble(0).toInt()
                val rain = day.getJSONArray("precipitation_probability_max").optInt(0)
                val sky = when (code) {
                    0 -> "ясно"
                    1, 2 -> "небольшая облачность"
                    3 -> "пасмурно"
                    45, 48 -> "туман"
                    51, 53, 55 -> "морось"
                    61, 63, 65, 80, 81, 82 -> "дождь"
                    71, 73, 75, 77, 85, 86 -> "снег"
                    95, 96, 99 -> "гроза"
                    else -> "переменная облачность"
                }
                val answer = "В Сухуме сейчас " + sky + ", " + temp + " градусов. По ощущениям " + feels +
                    ". Ветер " + wind + " километров в час. Сегодня от " + low + " до " + high +
                    " градусов, вероятность осадков до " + rain + " процентов."
                mainHandler.post {
                    dashboard.setStatus("ПОГОДА • СУХУМ", answer)
                    speak(answer)
                    saveHistory("Какая погода?", answer)
                }
            } catch (_: Exception) {
                mainHandler.post {
                    val message = "Не удалось получить прогноз. Проверь интернет и попробуй ещё раз."
                    dashboard.setStatus("ПОГОДА НЕДОСТУПНА", message); speak(message)
                }
            }
        }
    }

    private fun startTimerCommand(command: String) {
        val match = Regex("(\\d+)\\s*(секунд|секунды|секунду|сек|минут|минуты|минуту|мин|час|часа|часов)").find(command)
        if (match == null) { speak("На какое время поставить таймер? Например, на 5 минут."); return }
        val amount = match.groupValues[1].toLongOrNull() ?: return
        val unit = match.groupValues[2]
        val factor = if (unit.startsWith("сек")) 1000L else if (unit.startsWith("мин")) 60000L else 3600000L
        val duration = (amount * factor).coerceIn(1000L, 86400000L)
        activeTimer?.cancel()
        activeTimer = object : android.os.CountDownTimer(duration, 1000L) {
            override fun onTick(left: Long) {
                val seconds = left / 1000L
                val display = if (seconds >= 3600) (seconds / 3600).toString() + " ч " + ((seconds % 3600) / 60) + " мин"
                    else if (seconds >= 60) (seconds / 60).toString() + " мин " + (seconds % 60) + " сек"
                    else seconds.toString() + " сек"
                dashboard.setStatus("ТАЙМЕР", "Осталось " + display)
            }
            override fun onFinish() {
                dashboard.setStatus("ТАЙМЕР ЗАВЕРШЁН", "Время вышло.")
                speak("Время вышло. Таймер завершён.")
            }
        }.start()
        speak("Таймер запущен.")
        dashboard.setStatus("ТАЙМЕР ЗАПУЩЕН", "Отсчёт начался.")
    }

    private fun openAlarm() {
        try {
            startActivity(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_SKIP_UI, false))
            speak("Открываю будильник.")
        } catch (_: Exception) { speak("На телефоне не найдено приложение часов.") }
    }

    private fun calculate(source: String): Double? {
        val input = source.replace(" ", "")
        if (input.isBlank() || input.any { it !in "0123456789.+-*/()%" }) return null
        return try {
            class Parser(val text: String) {
                var pos = 0
                fun parse(): Double {
                    val result = expression()
                    if (pos != text.length || !result.isFinite()) throw IllegalArgumentException()
                    return result
                }
                fun expression(): Double {
                    var value = term()
                    while (pos < text.length && (text[pos] == '+' || text[pos] == '-')) {
                        val op = text[pos++]; val next = term()
                        value = if (op == '+') value + next else value - next
                    }
                    return value
                }
                fun term(): Double {
                    var value = factor()
                    while (pos < text.length && (text[pos] == '*' || text[pos] == '/' || text[pos] == '%')) {
                        val op = text[pos++]; val next = factor()
                        if ((op == '/' || op == '%') && next == 0.0) throw IllegalArgumentException()
                        value = when (op) { '*' -> value * next; '/' -> value / next; else -> value % next }
                    }
                    return value
                }
                fun factor(): Double {
                    if (pos < text.length && text[pos] == '-') { pos++; return -factor() }
                    if (pos < text.length && text[pos] == '+') { pos++; return factor() }
                    if (pos < text.length && text[pos] == '(') {
                        pos++; val value = expression()
                        if (pos >= text.length || text[pos++] != ')') throw IllegalArgumentException()
                        return value
                    }
                    val start = pos
                    while (pos < text.length && (text[pos].isDigit() || text[pos] == '.')) pos++
                    if (start == pos) throw IllegalArgumentException()
                    return text.substring(start, pos).toDouble()
                }
            }
            Parser(input).parse()
        } catch (_: Exception) { null }
    }

    private fun speak(text: String) { if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply") }

    override fun onDestroy() {
        activeTimer?.cancel()
        backgroundWorker.shutdownNow()
        tts?.stop(); tts?.shutdown()
        super.onDestroy()
    }
}
