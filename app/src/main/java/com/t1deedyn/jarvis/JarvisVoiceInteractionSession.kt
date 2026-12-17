package com.t1deedyn.jarvis

import android.content.Intent
import android.service.voice.VoiceInteractionSession

/**
 * Minimal system assistant session. Invoking the assistant opens J.A.R.V.I.S.;
 * it does not silently activate the microphone or claim hotword support.
 */
class JarvisVoiceInteractionSession(context: android.content.Context) : VoiceInteractionSession(context) {
    override fun onShow(args: android.os.Bundle?, showFlags: Int) {
        setUiEnabled(false)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_ASSISTANT_LAUNCH
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startVoiceActivity(intent)
        } finally {
            finish()
        }
    }
}
