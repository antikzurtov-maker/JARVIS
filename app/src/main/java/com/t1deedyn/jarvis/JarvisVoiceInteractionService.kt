package com.t1deedyn.jarvis

import android.service.voice.VoiceInteractionService

/**
 * Android keeps the selected voice-interaction service available for assistant entry points.
 * Actual microphone capture is deliberately not started here; it remains user-controlled.
 */
class JarvisVoiceInteractionService : VoiceInteractionService()
