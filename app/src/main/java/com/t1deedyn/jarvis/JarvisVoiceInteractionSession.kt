package com.t1deedyn.jarvis

import android.content.Context
import android.content.Intent
import android.service.voice.VoiceInteractionSession

/**
 * Uses Android's supported voice-activity launch path for a pending command.
 */
class JarvisVoiceInteractionSession(private val appContext: Context) : VoiceInteractionSession(appContext) {
    override fun onShow(args: android.os.Bundle?, showFlags: Int) {
        setUiEnabled(false)
        val queue = appContext.getSharedPreferences("jarvis_voice_queue", Context.MODE_PRIVATE)
        val pending = queue.getString("pending_command", null)?.trim().orEmpty()
        val intent = Intent(appContext, MainActivity::class.java).apply {
            action = MainActivity.ACTION_ASSISTANT_LAUNCH
            if (pending.isNotBlank()) putExtra(MainActivity.EXTRA_ASSISTANT_COMMAND, pending)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startVoiceActivity(intent)
        } finally {
            finish()
        }
    }
}
