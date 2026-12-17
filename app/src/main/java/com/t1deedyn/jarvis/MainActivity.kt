package com.t1deedyn.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import android.net.Uri
import android.os.Bundle
import android.os.Build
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
import org.json.JSONObject

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var dashboard: JarvisDashboardView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingWakePermission = false
    private var pendingCommandCapture = false
    private var continuousListening = false
    private var activityResumed = false
    private var voiceReceiverRegistered = false
    private val voiceReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                VoiceCaptureService.ACTION_STATUS -> dashboard.setStatus(intent.getStringExtra(VoiceCaptureService.EXTRA_TITLE) ?: "ГОЛОСОВОЙ РЕЖИМ", intent.getStringExtra(VoiceCaptureService.EXTRA_DETAIL) ?: "")
                VoiceCaptureService.ACTION_COMMAND -> consumePendingVoiceCommand()
            }
        }
    }
    private fun consumePendingVoiceCommand() {
        val queue = getSharedPreferences("jarvis_voice_queue", MODE_PRIVATE)
        val pending = queue.getString("pending_command", null)?.trim().orEmpty()
        if (pending.isBlank()) return
        queue.edit().remove("pending_command").remove("pending_since").apply()
        handleCommand(pending)
    }

    private val backgroundWorker = Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var activeTimer: android.os.CountDownTimer? = null
    private val prefs by lazy { getSharedPreferences("jarvis_settings", MODE_PRIVATE) }
    private val localConversation by lazy { LocalConversationEngine() }
    private val memoryStore by lazy { JarvisMemoryStore(this) }
    private val skillRegistry by lazy { JarvisSkillRegistry() }

    companion object {
        private const val REQUEST_AUDIO = 410
        private const val REQUEST_NOTIFICATIONS = 412
        private const val REQUEST_ASSISTANT_ROLE = 413
        private const val VOICE_KEY = "voice_name"
        private const val PITCH_KEY = "voice_pitch"
        private const val RATE_KEY = "voice_rate"
        private const val THEME_KEY = "accent_color"
        const val EXTRA_WAKE_TEXT = "com.t1deedyn.jarvis.WAKE_TEXT"
        const val ACTION_ASSISTANT_LAUNCH = "com.t1deedyn.jarvis.ACTION_ASSISTANT_LAUNCH"
        const val EXTRA_ASSISTANT_COMMAND = "com.t1deedyn.jarvis.EXTRA_ASSISTANT_COMMAND"
        @Volatile var isUiVisible: Boolean = false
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
        handleAssistantIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
        handleAssistantIntent(intent)
    }

    private fun handleAssistantIntent(source: Intent?) {
        if (source?.action != ACTION_ASSISTANT_LAUNCH) return
        source.action = Intent.ACTION_MAIN
        val command = source.getStringExtra(EXTRA_ASSISTANT_COMMAND)?.trim().orEmpty()
        if (command.isNotBlank()) {
            getSharedPreferences("jarvis_voice_queue", MODE_PRIVATE).edit()
                .remove("pending_command").remove("pending_since").apply()
            dashboard.setStatus("КОМАНДА ОТ ПОМОЩНИКА", command)
            dashboard.postDelayed({ if (!isFinishing) handleCommand(command) }, 180)
        } else {
            dashboard.setStatus("СИСТЕМНЫЙ ВЫЗОВ", "Запускаю голосовой ввод по системному вызову.")
            dashboard.postDelayed({ if (!isFinishing) startCommandCapture() }, 350)
        }
    }

    private fun handleWakeIntent(source: Intent?) {
        val wakeText = source?.getStringExtra(EXTRA_WAKE_TEXT) ?: return
        stopService(Intent(this, VoiceCaptureService::class.java))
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
            engineSetSpeechListener()
        }
    }

    private fun applySavedVoiceSettings() {
        val engine = tts ?: return
        engine.setPitch(prefs.getFloat(PITCH_KEY, 1.0f).coerceIn(0.65f, 1.25f))
        engine.setSpeechRate(prefs.getFloat(RATE_KEY, 1.0f).coerceIn(0.65f, 1.25f))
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
        val running = VoiceCaptureService.isRunning
        val choices = arrayOf(if (running) "Выключить фоновое пробуждение" else "Включить фоновое пробуждение", "Как это работает")
        AlertDialog.Builder(this).setTitle("Слово пробуждения «Джарвис»")
            .setItems(choices) { _, which ->
                if (which == 0) {
                    if (running) {
                        stopService(Intent(this, VoiceCaptureService::class.java))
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
            startForegroundService(Intent(this, VoiceCaptureService::class.java).setAction(VoiceCaptureService.ACTION_START).putExtra(VoiceCaptureService.EXTRA_MODE, VoiceCaptureService.MODE_WAKE))
            dashboard.setStatus("ФОНОВОЕ ПРОБУЖДЕНИЕ ВКЛЮЧЕНО", "Скажи «Джарвис», чтобы вызвать помощника")
        } catch (e: Exception) {
            dashboard.setStatus("НЕ УДАЛОСЬ ЗАПУСТИТЬ", e.message ?: "Ограничение Android")
        }
    }

    private fun showControlSettings() {
        val choices = arrayOf("Настроить голос", "Цвет интерфейса", "Информация о J.A.R.V.I.S.", "Возможности помощника", "Каталог навыков", "Назначить помощником Android")
        AlertDialog.Builder(this).setTitle("Панель управления")
            .setItems(choices) { _, index ->
                when (index) {
                    0 -> showVoiceSettings()
                    1 -> showThemeSettings()
                    2 -> AlertDialog.Builder(this).setTitle("J.A.R.V.I.S. 2.4")
                        .setMessage("Локальный голосовой помощник. Команды, память и базовый диалог работают на устройстве. Интернет не требуется для локальных функций.")
                        .setPositiveButton("Закрыть", null).show()
                    3 -> AlertDialog.Builder(this).setTitle("Возможности J.A.R.V.I.S.")
                        .setMessage("Открытие приложений, погода, время и дата, таймер, будильник, калькулятор, навигация, поиск музыки, заметки и история диалога.")
                        .setPositiveButton("Понятно", null).show()
                    4 -> showSkillsCatalog()
                    5 -> requestAssistantRole()
                }
            }.setNegativeButton("Отмена", null).show()
    }


    private fun requestAssistantRole() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            AlertDialog.Builder(this).setTitle("Недоступно")
                .setMessage("Выбор помощника через системную роль доступен начиная с Android 10.")
                .setPositiveButton("Понятно", null).show()
            return
        }
        val roles = getSystemService(android.app.role.RoleManager::class.java)
        if (roles == null || !roles.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT)) {
            dashboard.setStatus("РОЛЬ НЕДОСТУПНА", "Эта прошивка не предоставляет выбор стороннего помощника.")
            return
        }
        if (roles.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)) {
            dashboard.setStatus("J.A.R.V.I.S. ВЫБРАН", "Он уже назначен системным помощником.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Системный помощник Android")
            .setMessage("Можно назначить J.A.R.V.I.S. помощником по системному вызову. Android покажет собственное окно подтверждения. Это не включает скрытую запись: микрофон должен быть явно запущен, а его работу будет показывать уведомление. Поддержка пробуждения при заблокированном экране зависит от прошивки.")
            .setNegativeButton("Не сейчас", null)
            .setPositiveButton("Продолжить") { _, _ ->
                try {
                    startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT), REQUEST_ASSISTANT_ROLE)
                } catch (e: Exception) {
                    dashboard.setStatus("НЕ УДАЛОСЬ ОТКРЫТЬ НАСТРОЙКУ", e.message ?: "Системная ошибка")
                }
            }.show()
    }

    @Deprecated("Deprecated by Android; retained for API 26 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_ASSISTANT_ROLE) {
            val roles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) getSystemService(android.app.role.RoleManager::class.java) else null
            val held = roles?.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT) == true
            dashboard.setStatus(
                if (held) "J.A.R.V.I.S. НАЗНАЧЕН" else "НАЗНАЧЕНИЕ ОТМЕНЕНО",
                if (held) "Системный вызов помощника теперь направляется в J.A.R.V.I.S." else "Системный помощник не изменён."
            )
        }
    }

    private fun showSkillsCatalog() {
        val descriptions = skillRegistry.availableSkills.map { "• " + it.description }
        val message = descriptions.joinToString("\n\n") +
            "\n\nВсе перечисленные навыки работают локально и не отправляют команды на внешний ИИ-сервис."
        AlertDialog.Builder(this)
            .setTitle("Навыки J.A.R.V.I.S.")
            .setMessage(message)
            .setPositiveButton("Понятно", null)
            .show()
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
        val voices = engine.voices?.filter { it.locale.language == "ru" }
            ?.sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }.thenBy { it.name })
            ?: emptyList()
        if (voices.isEmpty()) {
            dashboard.setStatus("НЕТ РУССКИХ ГОЛОСОВ", "Установи голосовые данные Android")
            openTtsSettings()
            return
        }

        fun voiceLabel(voice: android.speech.tts.Voice): String {
            val readableName = voice.name.replace(Regex("[-_]"), " ")
                .replace(Regex("\\s+"), " ").take(34)
            val quality = when {
                voice.quality >= android.speech.tts.Voice.QUALITY_VERY_HIGH -> "высокое качество"
                voice.quality >= android.speech.tts.Voice.QUALITY_HIGH -> "хорошее качество"
                else -> "стандарт"
            }
            val connection = if (voice.isNetworkConnectionRequired) " • онлайн" else " • офлайн"
            return "$readableName • $quality$connection"
        }

        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 4) }
        val profileSpinner = Spinner(this)
        val profiles = listOf("Естественный", "Спокойный низкий", "Бодрый")
        profileSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, profiles)
        layout.addView(TextView(this).apply { text = "Манера речи" })
        layout.addView(profileSpinner)

        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, voices.map(::voiceLabel))
        layout.addView(TextView(this).apply { text = "Русские голоса Android" })
        layout.addView(spinner)
        val selected = voices.indexOfFirst { it.name == prefs.getString(VOICE_KEY, null) }
        spinner.setSelection(selected.coerceAtLeast(0))

        val pitchLabel = TextView(this).apply { text = "Высота голоса" }
        val pitch = SeekBar(this).apply { max = 100; progress = (((prefs.getFloat(PITCH_KEY, 1.0f).coerceIn(0.65f, 1.25f) - 0.65f) / 0.60f) * 100).toInt() }
        val rateLabel = TextView(this).apply { text = "Скорость речи" }
        val rate = SeekBar(this).apply { max = 100; progress = (((prefs.getFloat(RATE_KEY, 1.0f).coerceIn(0.65f, 1.25f) - 0.65f) / 0.60f) * 100).toInt() }
        pitchLabel.text = "Высота голоса: ${(prefs.getFloat(PITCH_KEY, 1.0f).coerceIn(0.65f, 1.25f) * 100).toInt()}%"
        rateLabel.text = "Скорость речи: ${(prefs.getFloat(RATE_KEY, 1.0f).coerceIn(0.65f, 1.25f) * 100).toInt()}%"
        var ignoreInitialProfileSelection = true

        profileSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                if (ignoreInitialProfileSelection) { ignoreInitialProfileSelection = false; return }
                val (p, r) = when (position) {
                    1 -> 0.88f to 0.92f
                    2 -> 1.04f to 1.06f
                    else -> 1.0f to 1.0f
                }
                pitch.progress = (((p - 0.65f) / 0.006f).toInt()).coerceIn(0, 100)
                rate.progress = (((r - 0.65f) / 0.006f).toInt()).coerceIn(0, 100)
                engine.setPitch(p); engine.setSpeechRate(r)
                prefs.edit().putFloat(PITCH_KEY, p).putFloat(RATE_KEY, r).apply()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        layout.addView(pitchLabel); layout.addView(pitch); layout.addView(rateLabel); layout.addView(rate)

        fun scaled(progress: Int) = 0.65f + progress * 0.006f
        pitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, progress: Int, user: Boolean) {
                val value = scaled(progress)
                pitchLabel.text = "Высота голоса: ${(value * 100).toInt()}%"
                engine.setPitch(value); prefs.edit().putFloat(PITCH_KEY, value).apply()
            }
            override fun onStartTrackingTouch(b: SeekBar?) = Unit
            override fun onStopTrackingTouch(b: SeekBar?) = Unit
        })
        rate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, progress: Int, user: Boolean) {
                val value = scaled(progress)
                rateLabel.text = "Скорость речи: ${(value * 100).toInt()}%"
                engine.setSpeechRate(value); prefs.edit().putFloat(RATE_KEY, value).apply()
            }
            override fun onStartTrackingTouch(b: SeekBar?) = Unit
            override fun onStopTrackingTouch(b: SeekBar?) = Unit
        })
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                voices.getOrNull(position)?.let {
                    engine.voice = it
                    prefs.edit().putString(VOICE_KEY, it.name).apply()
                    dashboard.setStatus("ГОЛОС ИЗМЕНЁН", voiceLabel(it).take(48))
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }

        AlertDialog.Builder(this).setTitle("Голос J.A.R.V.I.S.")
            .setMessage("Список зависит от голосовых пакетов, установленных в Android. Более качественные голоса отмечены отдельно.")
            .setView(layout)
            .setPositiveButton("Прослушать") { _, _ -> speak("Привет. Я на связи. Команда принята, сейчас всё сделаем.") }
            .setNeutralButton("Добавить голоса") { _, _ -> openTtsSettings() }
            .setNegativeButton("Готово", null).show()
    }

    private fun openTtsSettings() {
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (_: Exception) {
            try { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (_: Exception) { Toast.makeText(this, "Открой настройки Android и найди «Синтез речи».", Toast.LENGTH_LONG).show() }
        }
    }

    private fun startVoiceInput() {
        if (VoiceCaptureService.isRunning) {
            stopService(Intent(this, VoiceCaptureService::class.java).setAction(VoiceCaptureService.ACTION_STOP))
                dashboard.setStatus("ГОЛОСОВОЙ РЕЖИМ ВЫКЛЮЧЕН", "Фоновый микрофон остановлен")
        } else startCommandCapture()
    }

    private fun startCommandCapture() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingCommandCapture = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        try {
            startForegroundService(Intent(this, VoiceCaptureService::class.java).setAction(VoiceCaptureService.ACTION_START).putExtra(VoiceCaptureService.EXTRA_MODE, VoiceCaptureService.MODE_COMMAND))
            continuousListening = true
            dashboard.setStatus("ГОЛОСОВОЙ РЕЖИМ", "Микрофоном управляет отдельный сервис")
        } catch (e: Exception) {
            dashboard.setStatus("НЕ УДАЛОСЬ ЗАПУСТИТЬ", e.message ?: "Ограничение Android")
        }
    }

    private fun scheduleListeningRestart(delay: Long) = Unit

    private fun engineSetSpeechListener() {
        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onError(utteranceId: String?) {
                mainHandler.post { scheduleListeningRestart(500L) }
            }
            override fun onDone(utteranceId: String?) {
                mainHandler.post { scheduleListeningRestart(550L) }
            }
        })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        if (requestCode == REQUEST_AUDIO) {
            if (granted && pendingWakePermission) {
                pendingWakePermission = false
                startWakeService()
            } else if (granted) startCommandCapture()
            else {
                pendingWakePermission = false
                dashboard.setStatus("МИКРОФОН НЕ РАЗРЕШЁН", "Включи разрешение в настройках")
            }
        } else if (requestCode == REQUEST_NOTIFICATIONS) {
            if (granted && pendingCommandCapture) {
                pendingCommandCapture = false
                startCommandCapture()
            } else if (granted) {
                pendingWakePermission = false
                startWakeService()
            }
            else dashboard.setStatus("НУЖНЫ УВЕДОМЛЕНИЯ", "Разреши уведомление для видимого контроля фонового микрофона")
        }
    }

    private fun handleCommand(raw: String) {
        dashboard.setLastCommand(raw)
        when (val appCommand = AppCommandParser.parse(raw)) {
            is AppCommand.OpenApp -> { executeOpenApp(appCommand.query, raw); return }
            is AppCommand.CloseApp -> { executeCloseApp(appCommand.query); return }
            AppCommand.GoHome -> { goHome(); return }
            AppCommand.GoBack -> { onBackPressed(); return }
            null -> Unit
        }

        val cleaned = raw.trim().trimEnd('.', '!', '?')
        val command = cleaned.lowercase(Locale("ru", "RU")).replace(Regex("[,!?]+"), " ").replace(Regex("\\s+"), " ")
        if (command.contains("покажи приложения") || command.contains("открой список приложений")) { showInstalledApps(); return }
        if (handleMusicRequest(cleaned, command)) return
        if (handleNavigationRequest(cleaned, command)) return
        if (command == "настройки" || command.contains("настройки голоса") || command.contains("цвет интерфейса") || command.contains("измени цвет") || command.contains("сменить тему")) { showControlSettings(); return }
        if (handleDynamicOpen(cleaned, command)) return
        skillRegistry.execute(raw, command)?.let { answer ->
            dashboard.setStatus("КОМАНДА ОБРАБОТАНА", answer)
            speak(answer)
            memoryStore.appendHistory(raw, answer)
            return
        }
        val answer = when {
            command.startsWith("запомни ") || command.startsWith("сохрани в память ") -> {
                val fact = cleaned.substringAfter("запомни", cleaned.substringAfter("сохрани в память", "")).trimStart(' ', ',', ':')
                if (fact.isBlank()) "Скажи, что именно сохранить."
                else { val m = memoryStore.loadNotes(); m.add(fact); memoryStore.saveNotes(m); "Сохранил. В памяти ${m.size} записей." }
            }
            command.contains("что ты помнишь") || command.contains("покажи память") || command.contains("мои заметки") -> {
                val m = memoryStore.loadNotes()
                if (m.isEmpty()) "Память пока пуста." else "В памяти ${m.size} записей. Последние: " + m.takeLast(8).joinToString(". ")
            }
            command.contains("забудь всё") || command.contains("очисти память") -> { memoryStore.saveNotes(emptyList()); "Локальная память очищена." }
            command.startsWith("забудь ") || command.startsWith("удали заметку ") -> {
                val target = command.removePrefix("забудь ").removePrefix("удали заметку ").trim()
                val items = memoryStore.loadNotes()
                val remaining = items.filterNot { it.lowercase(Locale("ru", "RU")).contains(target) }
                val removed = items.size - remaining.size
                memoryStore.saveNotes(remaining)
                if (removed > 0) "Удалил " + removed + " подходящих заметок." else "Не нашёл заметку с таким текстом."
            }
            command.contains("очисти историю") -> { memoryStore.clearHistory(); "История диалога очищена." }
            listOf("youtube", "ютуб", "ютьюб", "видео", "ролик").any(command::contains) -> { openApp("com.google.android.youtube", "https://www.youtube.com", "Открываю YouTube"); return }
            listOf("telegram", "телеграм", "телеграмм", "тг", "сообщения").any(command::contains) -> { openApp("org.telegram.messenger", "https://t.me", "Открываю Telegram"); return }
            command.contains("какая сегодня дата") || command.contains("какое сегодня число") || command.contains("какая дата") || command.contains("сегодняшняя дата") || command == "дата" -> "Сегодня ${SimpleDateFormat("d MMMM yyyy", Locale("ru", "RU")).format(Date())}."
            command.contains("таймер") -> { startTimerCommand(command); return }
            command.contains("будильник") -> { openAlarm(); return }
            command.contains("посчитай") || command.contains("сколько будет") || command.contains("вычисли") -> {
                val expression = cleaned.substringAfter("посчитай", cleaned.substringAfter("сколько будет", cleaned.substringAfter("вычисли", "")))
                    .replace("умножить на", "*").replace("разделить на", "/").replace("плюс", "+").replace("минус", "-").replace(",", ".").trim()
                val value = ExpressionCalculator.evaluate(expression)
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
                localConversation.reply(raw, memoryStore.loadNotes(), memoryStore.loadHistory())
            }
        }
        dashboard.setStatus("КОМАНДА ОБРАБОТАНА", answer)
        speak(answer)
        memoryStore.appendHistory(raw, answer)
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

    private fun executeOpenApp(query: String, originalCommand: String) {
        val canonical = AppTargetResolver.canonicalName(query)
        val candidates = AppTargetResolver.packageCandidates(query)
        val installed = candidates.firstNotNullOfOrNull { pkg ->
            packageManager.getLaunchIntentForPackage(pkg)?.let { pkg to it }
        }
        val app = if (installed != null) {
            val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(installed.first, 0)).toString() } catch (_: Exception) { canonical }
            AppEntry(label, installed.first)
        } else {
            val apps = installedApps()
            apps.firstOrNull { normalized(it.label) == canonical }
                ?: apps.firstOrNull { normalized(it.label) == normalized(query) }
                ?: apps.firstOrNull { normalized(it.label).contains(canonical) && canonical.length > 2 }
                ?: apps.firstOrNull { normalized(it.label).contains(normalized(query)) && normalized(query).length > 2 }
        }
        if (app == null) {
            val display = when (canonical) {
                "telegram" -> "Telegram"
                "whatsapp" -> "WhatsApp"
                "whatsapp business" -> "WhatsApp Business"
                "tiktok" -> "TikTok"
                "instagram" -> "Instagram"
                else -> query
            }
            val message = "$display не найдено среди установленных приложений."
            dashboard.setStatus("ПРИЛОЖЕНИЕ НЕ НАЙДЕНО", message)
            speak(message)
            memoryStore.appendHistory(originalCommand, message)
            return
        }
        try {
            val launch = packageManager.getLaunchIntentForPackage(app.packageName) ?: throw ActivityNotFoundException()
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
            val message = "Открываю ${app.label}."
            dashboard.setStatus("КОМАНДА ВЫПОЛНЕНА", message)
            speak(message)
            memoryStore.appendHistory(originalCommand, message)
        } catch (_: Exception) {
            val message = "Не получилось открыть ${app.label}. Проверь, доступно ли приложение."
            dashboard.setStatus("НЕ УДАЛОСЬ ОТКРЫТЬ", message)
            speak(message)
        }
    }

    private fun executeCloseApp(query: String) {
        val canonical = AppTargetResolver.canonicalName(query)
        val display = when (canonical) {
            "telegram" -> "Telegram"
            "whatsapp" -> "WhatsApp"
            "whatsapp business" -> "WhatsApp Business"
            "tiktok" -> "TikTok"
            "instagram" -> "Instagram"
            else -> query
        }
        val message = "Android не разрешает помощнику принудительно завершать $display. Возвращаю на главный экран."
        dashboard.setStatus("СВОРАЧИВАЮ ПРИЛОЖЕНИЕ", message)
        speak(message)
        goHome()
    }

    private fun goHome() {
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(home)
        } catch (_: Exception) {
            dashboard.setStatus("НЕ УДАЛОСЬ ПЕРЕЙТИ ДОМОЙ", "Android не предоставил главный экран")
        }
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
                    memoryStore.appendHistory("Какая погода?", answer)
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


    private fun speak(text: String) { if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply") else scheduleListeningRestart(900L) }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        isUiVisible = true
        if (!voiceReceiverRegistered) {
            val filter = android.content.IntentFilter().apply {
                addAction(VoiceCaptureService.ACTION_STATUS)
                addAction(VoiceCaptureService.ACTION_COMMAND)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(voiceReceiver, filter, RECEIVER_NOT_EXPORTED)
            else registerReceiver(voiceReceiver, filter)
            voiceReceiverRegistered = true
        }
        consumePendingVoiceCommand()
    }

    override fun onPause() {
        activityResumed = false
        isUiVisible = false
        if (voiceReceiverRegistered) {
            unregisterReceiver(voiceReceiver)
            voiceReceiverRegistered = false
        }
        super.onPause()
    }

    override fun onDestroy() {
        continuousListening = false
        mainHandler.removeCallbacksAndMessages(null)
        activeTimer?.cancel()
        backgroundWorker.shutdownNow()
        tts?.stop(); tts?.shutdown()
        super.onDestroy()
    }
}