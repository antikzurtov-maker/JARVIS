package com.t1deedyn.jarvis

import android.os.Bundle
import android.service.voice.VoiceInteractionService

/**
 * Android-managed assistant entry point. The system keeps the selected service
 * available and controls when its session may be displayed.
 */
class JarvisVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        activeInstance = this
        ready = true
    }

    override fun onShutdown() {
        ready = false
        if (activeInstance === this) activeInstance = null
        super.onShutdown()
    }

    companion object {
        @Volatile private var activeInstance: JarvisVoiceInteractionService? = null
        @Volatile private var ready: Boolean = false

        fun requestCommandSession(): Boolean {
            val service = activeInstance ?: return false
            if (!ready) return false
            return try {
                service.showSession(Bundle().apply { putBoolean("jarvis_pending_command", true) }, 0)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
