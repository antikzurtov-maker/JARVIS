package com.t1deedyn.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var dashboard: JarvisDashboardView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val prefs by lazy { getSharedPreferences("jarvis_settings", MODE_PRIVATE) }

    companion object {
        private const val REQUEST_AUDIO = 410
        private const val REQUEST_SPEECH = 411
        private const val MEMORY_KEY = "approved_memories"
        private const val VOICE_KEY = "voice_name"
        private const val PITCH_KEY = "voice_pitch"
        private const val RATE_KEY = "voice_rate"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(5, 9, 18)
        window.navigationBarColor = android.graphics.Color.rgb(5, 9, 18)
        window.decorView.systemUiVisibility = 0
        dashboard = JarvisDashboardView(this) { action -> onDashboardAction(action) }
        setContentView(dashboard)
        tts = TextToSpeech(this, this)
        dashboard.setStatus("СИСТЕМА ГОТОВА", "Нажми на реактор и произнеси команду")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("ru", "RU"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
            applySavedVoiceSettings()
        }
    }

    private fun applySavedVoiceSettings() {
        val engine = tts ?: return
        engine.setPitch(prefs.getFloat(PITCH_KEY, 0.72f).coerceIn(0.5f, 1.5f))
        engine.setSpeechRate(prefs.getFloat(RATE_KEY, 0.88f).coerceIn(0.5f, 1.5f))
        val savedName = prefs.getString(VOICE_KEY, null)
        if (savedName != null) {
            engine.voices?.firstOrNull { it.name == savedName }?.let { engine.voice = it }
        }
    }

    private fun onDashboardAction(action: JarvisDashboardView.Action) {
        when (action) {
            JarvisDashboardView.Action.MICROPHONE -> startVoiceInput()
            JarvisDashboardView.Action.YOUTUBE -> openApp(
                "com.google.android.youtube",
                "https://www.youtube.com",
                "Открываю YouTube"
            )
            JarvisDashboardView.Action.TELEGRAM -> openApp(
                "org.telegram.messenger",
                "https://t.me",
                "Открываю Telegram"
            )
            JarvisDashboardView.Action.VOICE_SETTINGS -> showVoiceSettings()
        }
    }

    private fun showVoiceSettings() {
        val engine = tts
        if (!ttsReady || engine == null) {
            dashboard.setStatus("ГОЛОС ЕЩЁ ЗАГРУЖАЕТСЯ", "Попробуй открыть настройки через секунду")
            return
        }

        val allVoices = engine.voices?.sortedWith(compareBy<Voice>({ it.locale.displayName }, { it.name }))
            ?: emptyList()
        val russianVoices = allVoices.filter { it.locale.language == "ru" }
        val choices = if (russianVoices.isNotEmpty()) russianVoices else allVoices
        if (choices.isEmpty()) {
            dashboard.setStatus("НЕТ ДОСТУПНЫХ ГОЛОСОВ", "Установи голосовые данные в настройках Android")
            return
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 4)
        }
        val voiceLabel = TextView(this).apply { text = "Голос озвучки" }
        val spinner = Spinner(this)
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            choices.map { "${it.locale.displayName} • ${it.name}" }
        )
        spinner.adapter = adapter
        layout.addView(voiceLabel)
        layout.addView(spinner)

        val savedVoice = prefs.getString(VOICE_KEY, null)
        val selectedIndex = choices.indexOfFirst { it.name == savedVoice }.let { if (it >= 0) it else 0 }
        spinner.setSelection(selectedIndex)

        val pitchLabel = TextView(this).apply { text = "Высота голоса: ${(prefs.getFloat(PITCH_KEY, 0.72f) * 100).toInt()}%" }
        val pitch = SeekBar(this).apply {
            max = 100
            progress = ((prefs.getFloat(PITCH_KEY, 0.72f) - 0.5f) * 100f).toInt().coerceIn(0, 100)
        }
        val rateLabel = TextView(this).apply { text = "Скорость речи: ${(prefs.getFloat(RATE_KEY, 0.88f) * 100).toInt()}%" }
        val rate = SeekBar(this).apply {
            max = 100
            progress = ((prefs.getFloat(RATE_KEY, 0.88f) - 0.5f) * 100f).toInt().coerceIn(0, 100)
        }
        layout.addView(pitchLabel)
        layout.addView(pitch)
        layout.addView(rateLabel)
        layout.addView(rate)

        fun value(progress: Int) = 0.5f + progress / 100f
        pitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = value(progress)
                pitchLabel.text = "Высота голоса: ${(v * 100).toInt()}%"
                engine.setPitch(v)
                prefs.edit().putFloat(PITCH_KEY, v).apply()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        rate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = value(progress)
                rateLabel.text = "Скорость речи: ${(v * 100).toInt()}%"
                engine.setSpeechRate(v)
                prefs.edit().putFloat(RATE_KEY, v).apply()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                choices.getOrNull(position)?.let { voice ->
                    engine.voice = voice
                    prefs.edit().putString(VOICE_KEY, voice.name).apply()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }

        AlertDialog.Builder(this)
            .setTitle("Настройка голоса JARVIS")
            .setMessage("Доступны голоса, установленные в Android. Выбор и настройки сохраняются на устройстве.")
            .setView(layout)
            .setPositiveButton("Готово") { _, _ ->
                speak("Голосовая система настроена.")
                dashboard.setStatus("ГОЛОС НАСТРОЕН", "Профиль сохранён на устройстве")
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            dashboard.setStatus("НУЖЕН ДОСТУП К МИКРОФОНУ", "Разреши запись аудио для голосовых команд")
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Слушаю команду")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }

        try {
            dashboard.setStatus("СЛУШАЮ", "Произнеси команду на русском языке")
            startActivityForResult(intent, REQUEST_SPEECH)
        } catch (_: ActivityNotFoundException) {
            dashboard.setStatus("РАСПОЗНАВАНИЕ НЕДОСТУПНО", "На устройстве нет сервиса голосового ввода")
            speak("Сервис распознавания речи не найден.")
        }
    }

    @Deprecated("Uses the system speech recognizer activity for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SPEECH) {
            if (resultCode == RESULT_OK) {
                val phrase = data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    .orEmpty()
                if (phrase.isNotBlank()) handleCommand(phrase)
                else dashboard.setStatus("НЕ РАСПОЗНАНО", "Попробуй произнести команду ещё раз")
            } else {
                dashboard.setStatus("ОЖИДАНИЕ КОМАНДЫ", "Нажми на реактор, чтобы говорить")
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceInput()
        } else if (requestCode == REQUEST_AUDIO) {
            dashboard.setStatus("МИКРОФОН НЕ РАЗРЕШЁН", "Разрешение можно включить в настройках приложения")
        }
    }

    private fun handleCommand(raw: String) {
        val command = raw.lowercase(Locale("ru", "RU"))
        dashboard.setLastCommand(raw)

        when {
            command.startsWith("запомни ") || command.startsWith("запомни, ") -> {
                val fact = raw.substringAfter("запомни").trimStart(' ', ',', ':')
                if (fact.isBlank()) {
                    respond("Скажи после слова запомни, что именно сохранить.")
                } else {
                    val memories = prefs.getStringSet(MEMORY_KEY, emptySet())?.toMutableSet() ?: mutableSetOf()
                    memories.add(fact.take(240))
                    prefs.edit().putStringSet(MEMORY_KEY, memories.takeLast(50).toSet()).apply()
                    respond("Записал в память: $fact")
                }
            }
            command.contains("что ты помнишь") || command.contains("покажи память") -> {
                val memories = prefs.getStringSet(MEMORY_KEY, emptySet()).orEmpty().toList()
                respond(if (memories.isEmpty()) "Пока в памяти ничего нет." else "Я сохранил: " + memories.joinToString(". "))
            }
            command.contains("забудь всё") || command.contains("очисти память") -> {
                prefs.edit().remove(MEMORY_KEY).apply()
                respond("Локальная память очищена.")
            }
            listOf("youtube", "ютуб", "ютьюб").any(command::contains) -> {
                openApp("com.google.android.youtube", "https://www.youtube.com", "Выполняю. Открываю YouTube")
            }
            listOf("telegram", "телеграм", "телеграмм", "тг").any(command::contains) -> {
                openApp("org.telegram.messenger", "https://t.me", "Выполняю. Открываю Telegram")
            }
            command.contains("время") -> {
                val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                respond("Сейчас $time.")
            }
            command.contains("привет") || command.contains("здравствуй") -> {
                respond("Здравствуйте. Джарвис к вашим услугам.")
            }
            else -> {
                respond("Команда принята: $raw. Пока я умею открывать YouTube и Telegram, сообщать время и сохранять заметки в память.")
            }
        }
    }

    private fun respond(text: String) {
        dashboard.setStatus("КОМАНДА ВЫПОЛНЕНА", text)
        speak(text)
    }

    private fun openApp(packageName: String, fallbackUrl: String, spoken: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        try {
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
                dashboard.setStatus("КОМАНДА ВЫПОЛНЕНА", spoken)
                speak(spoken)
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
                dashboard.setStatus("ОТКРЫВАЮ ССЫЛКУ", "Приложение не найдено. Открываю веб-версию.")
                speak("Приложение не найдено. Открываю веб-версию.")
            }
        } catch (_: Exception) {
            dashboard.setStatus("НЕ УДАЛОСЬ ОТКРЫТЬ", "Проверь, установлено ли приложение")
            Toast.makeText(this, "Не удалось открыть приложение", Toast.LENGTH_SHORT).show()
        }
    }

    private fun speak(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
