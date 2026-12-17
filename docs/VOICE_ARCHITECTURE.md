# J.A.R.V.I.S. Voice System Rework

## Stage 1: architecture audit

Audit date: 2026-12-17  
Baseline: Android app, Kotlin, minSdk 26, compileSdk/targetSdk 35, version 2.4-alpha.

### Confirmed defects in the current implementation

1. `MainActivity.onPause()` always destroys its `SpeechRecognizer`. Moving to Telegram, WhatsApp, the launcher, or another app pauses the activity and therefore ends foreground-app listening.
2. `MainActivity` and `JarvisWakeService` own separate recognizers. The activity stops the wake service when it starts its own recognizer, so the two modes are mutually exclusive and can race during lifecycle transitions.
3. The current always-on attempt uses Android `SpeechRecognizer` in a restart loop. Android explicitly documents that this API may stream audio to remote servers and is not intended for continuous recognition because of battery and bandwidth costs.
4. The wake service only detects a phrase containing "джарвис"; it does not own the complete command session. It opens the activity and stops itself, returning microphone ownership to activity-bound code.
5. App command routing is inconsistent: dynamic launcher-label matching exists, but Telegram has a separate hard-coded branch, WhatsApp/TikTok/Instagram are not explicitly aliased, and no close/back/home intent parser exists.
6. `handleCommand` sends unknown commands into conversational fallback. This can produce irrelevant speech for commands that should instead be classified as unsupported or ambiguous.
7. There is no single state machine, no structured recognition/command event log, and no reliable distinction between wake-word detection, command capture, speech output, retry, paused, and stopped states.

### Target architecture

- One foreground microphone service is the sole owner of audio capture.
- A local keyword detector performs wake-word detection. It must not require an activity to remain resumed.
- After wake detection, a command recognizer captures one command and returns to keyword detection after the response.
- A command router classifies intents before execution. App aliases and installed launcher activities are resolved separately from conversational replies.
- A speech-output coordinator serializes TTS and prevents the assistant from recognizing its own voice.
- The activity is a UI/controller only. It observes service state and sends explicit start/stop/settings actions; it never creates a competing recognizer.
- Every microphone session remains visible to the user through a persistent notification and an explicit stop action.

### Android platform constraints

- Microphone foreground services must be started while the app has a visible activity and the user has granted microphone permission. Android 14+ applies while-in-use restrictions to microphone foreground services.
- The microphone service must declare the microphone foreground-service type and its matching permission.
- A foreground service can continue user-started microphone capture while the activity is backgrounded, but Android, device firmware, battery optimization, microphone privacy controls, and force-stop can still interrupt it.
- No ordinary app can keep listening while the device is powered off.
- Android does not provide an ordinary third-party app with a general API to force-stop another app. "Close" will mean a safe navigation action such as Home or Back, not killing another app's process.
- The service must not auto-start microphone capture invisibly at boot. Listening is explicitly enabled by the user from the visible app UI.

### Implementation decisions to validate

1. Evaluate an offline keyword detector and Russian offline command-recognition option. Prefer a local model and avoid continuous use of Android `SpeechRecognizer` for wake-word detection.
2. Keep the wake detector lightweight; load command recognition only after wake detection where the selected engine supports this split.
3. Confirm model size, license, Android ABI compatibility, cold-start time, RAM, and performance on the user's phone before committing to a model.
4. Keep a system-recognition fallback as an explicit alternative if the offline model is too large or too slow. Do not silently claim offline behavior when the platform recognizer may use a network.
5. Implement command aliases for Telegram, WhatsApp, TikTok, Instagram and launcher-discovered apps, with deterministic matching and ambiguity handling.


### Revised background integration decision

A normal microphone foreground service started from the visible activity can continue user-started capture after the activity is backgrounded, subject to Android and OEM restrictions. However, a foreground service notification alone does not grant a general exemption to launch other apps' activities from the background.

To satisfy the intended assistant behavior as far as Android permits, implement an optional Android Assistant role integration:

- Provide a real `VoiceInteractionService` and its required `VoiceInteractionSessionService` / `VoiceInteractionSession` components.
- Offer the system `RoleManager.ROLE_ASSISTANT` consent flow. Do not silently change the default assistant.
- Use the active assistant integration as the system-managed entry point for voice interaction and for launching destination activities through the supported voice-session API.
- Keep the ordinary in-app / foreground-service mode as a fallback when the user does not choose J.A.R.V.I.S. as the default assistant. Clearly explain that some background launch behavior may be unavailable in this fallback.
- Investigate whether the device supports a system hotword detector for a custom phrase. If not, use the local Vosk software detector only after confirming it can capture audio reliably in the selected assistant service context. Do not claim DSP-level or guaranteed always-on detection.

The selected `VoiceInteractionService` is kept running by Android to support hotwording. Android's own guidance requires the paired session service/session for a complete assistant implementation. The assistant role is user-selectable and must be requested through the system role-consent flow.

### State machine

`STOPPED -> STARTING -> WAKE_LISTENING -> COMMAND_LISTENING -> PROCESSING -> SPEAKING -> WAKE_LISTENING`

Recoverable errors transition through `RECOVERING` with bounded backoff. Permission denial, microphone privacy disablement, user stop, and unrecoverable service errors transition to `STOPPED` or a clearly reported blocked state. There must never be two active microphone owners.

### Test matrix

- Start and stop listening from the visible activity.
- Press Home and launch/switch between Telegram, WhatsApp, TikTok and Instagram.
- Lock and unlock the screen while the service is already running.
- Speak multiple commands in succession without touching the UI.
- Speak during TTS and verify no self-trigger loop.
- Test no speech, noisy audio, network loss (if a network recognizer fallback is used), recognizer busy, permission revocation, and microphone privacy toggle.
- Test screen rotation/activity recreation and process/service recreation.
- Verify persistent notification and explicit stop action.
- Verify app not installed, ambiguous app name, and unavailable launch intent.
- Verify "close app" is implemented as navigation, never force-stop.

### Stage completion criteria

Stage 1 is complete when the existing lifecycle defects, service ownership conflict, routing gaps, Android restrictions, target architecture, and test matrix are documented. No user-facing behavior is changed in this audit-only stage.
