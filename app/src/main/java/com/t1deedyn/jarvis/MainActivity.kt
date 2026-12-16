package com.t1deedyn.jarvis

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var dashboard: JarvisDashboardView
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    companion object {
        private const val REQUEST_AUDIO = 410
        private const val REQUEST_SPEECH = 411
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
            tts?.setPitch(0.72f)
            tts?.setSpeechRate(0.88f)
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
        }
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
            listOf("youtube", "ютуб", "ютьюб").any(command::contains) -> {
                openApp("com.google.android.youtube", "https://www.youtube.com", "Выполняю. Открываю YouTube")
            }
            listOf("telegram", "телеграм", "телеграмм", "тг").any(command::contains) -> {
                openApp("org.telegram.messenger", "https://t.me", "Выполняю. Открываю Telegram")
            }
            command.contains("время") -> {
                val time = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())
                val response = "Сейчас $time."
                dashboard.setStatus("КОМАНДА ВЫПОЛНЕНА", response)
                speak(response)
            }
            command.contains("привет") || command.contains("здравствуй") -> {
                val response = "Здравствуйте. Джарвис к вашим услугам."
                dashboard.setStatus("НА СВЯЗИ", response)
                speak(response)
            }
            else -> {
                val response = "Команда принята: $raw. Пока я умею открывать YouTube и Telegram, а также сообщать время."
                dashboard.setStatus("КОМАНДА ПОЛУЧЕНА", response)
                speak(response)
            }
        }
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
