package com.t1deedyn.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import java.util.Locale

class JarvisWakeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isStopping = false
    private var wakeTriggered = false
    private var cpuWakeLock: PowerManager.WakeLock? = null

    companion object {
        const val ACTION_STOP = "com.t1deedyn.jarvis.STOP_WAKE"
        @Volatile var isRunning: Boolean = false
            private set
        private const val CHANNEL_ID = "jarvis_wake_channel"
        private const val NOTIFICATION_ID = 731
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        isRunning = true
        startForeground(NOTIFICATION_ID, buildNotification())
        acquireCpuWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListeningAndSelf()
            return START_NOT_STICKY
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopListeningAndSelf()
            return START_NOT_STICKY
        }
        startRecognition()
        return START_STICKY
    }

    private fun acquireCpuWakeLock() {
        try {
            val manager = getSystemService(POWER_SERVICE) as PowerManager
            cpuWakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JARVIS:WakeListener")
            cpuWakeLock?.setReferenceCounted(false)
            cpuWakeLock?.acquire(6L * 60L * 60L * 1000L)
        } catch (_: Exception) { }
    }

    private fun startRecognition() {
        if (isStopping || wakeTriggered) return
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { speech ->
                speech.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit

                    override fun onError(error: Int) {
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            stopListeningAndSelf()
                        } else {
                            scheduleRestart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1600L else 900L)
                        }
                    }

                    override fun onResults(results: android.os.Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        val phrase = matches.firstOrNull().orEmpty().trim()
                        if (phrase.contains("джарвис", ignoreCase = true)) {
                            activateJarvis(phrase)
                        } else {
                            scheduleRestart(350L)
                        }
                    }

                    override fun onPartialResults(partialResults: android.os.Bundle?) = Unit
                })
                val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                }
                speech.startListening(request)
            }
        } catch (_: SecurityException) {
            stopListeningAndSelf()
        } catch (_: Exception) {
            scheduleRestart(1800L)
        }
    }

    private fun activateJarvis(phrase: String) {
        if (wakeTriggered || isStopping) return
        wakeTriggered = true
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
        recognizer = null
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_WAKE_TEXT, phrase)
        }
        try {
            startActivity(launch)
            stopListeningAndSelf()
        } catch (_: Exception) {
            val notification = buildNotification("Вызов услышан. Нажми, чтобы открыть JARVIS.", phrase)
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun scheduleRestart(delay: Long) {
        if (isStopping || wakeTriggered) return
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, delay)
    }

    private val restartRunnable = Runnable { startRecognition() }

    private fun stopListeningAndSelf() {
        if (isStopping) return
        isStopping = true
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
        recognizer = null
        try { if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release() } catch (_: Exception) { }
        cpuWakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "JARVIS: ожидание слова", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Показывает, что JARVIS ожидает слово пробуждения"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String = "Микрофон активен. Скажи «Джарвис».", wakePhrase: String? = null): Notification {
        val stopIntent = Intent(this, JarvisWakeService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 732, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val openIntent = Intent(this, MainActivity::class.java).apply {
            wakePhrase?.let { putExtra(MainActivity.EXTRA_WAKE_TEXT, it) }
        }
        val openPending = PendingIntent.getActivity(
            this, 733, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS ожидает вызова")
            .setContentText(message)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Остановить", stopPending)
            .build()
    }

    override fun onDestroy() {
        stopListeningAndSelf()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
