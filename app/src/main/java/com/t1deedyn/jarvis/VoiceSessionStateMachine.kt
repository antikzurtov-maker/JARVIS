package com.t1deedyn.jarvis

/**
 * Single source of truth for the voice session lifecycle.
 * Audio ownership and service callbacks must drive this state machine.
 */
enum class VoiceSessionState {
    STOPPED,
    STARTING,
    MODEL_LOADING,
    WAKE_LISTENING,
    COMMAND_LISTENING,
    PROCESSING,
    SPEAKING,
    RECOVERING,
    BLOCKED
}

class VoiceSessionStateMachine(initial: VoiceSessionState = VoiceSessionState.STOPPED) {
    var state: VoiceSessionState = initial
        private set

    fun transitionTo(next: VoiceSessionState): Boolean {
        if (next == state) return true
        if (next !in allowedTransitions.getValue(state)) return false
        state = next
        return true
    }

    fun stop() {
        state = VoiceSessionState.STOPPED
    }

    fun block() {
        state = VoiceSessionState.BLOCKED
    }

    companion object {
        private val allowedTransitions = mapOf(
            VoiceSessionState.STOPPED to setOf(VoiceSessionState.STARTING),
            VoiceSessionState.STARTING to setOf(VoiceSessionState.MODEL_LOADING, VoiceSessionState.WAKE_LISTENING, VoiceSessionState.RECOVERING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.MODEL_LOADING to setOf(VoiceSessionState.WAKE_LISTENING, VoiceSessionState.RECOVERING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.WAKE_LISTENING to setOf(VoiceSessionState.COMMAND_LISTENING, VoiceSessionState.RECOVERING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.COMMAND_LISTENING to setOf(VoiceSessionState.PROCESSING, VoiceSessionState.RECOVERING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.PROCESSING to setOf(VoiceSessionState.SPEAKING, VoiceSessionState.WAKE_LISTENING, VoiceSessionState.RECOVERING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.SPEAKING to setOf(VoiceSessionState.WAKE_LISTENING, VoiceSessionState.RECOVERING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.RECOVERING to setOf(VoiceSessionState.STARTING, VoiceSessionState.MODEL_LOADING, VoiceSessionState.WAKE_LISTENING, VoiceSessionState.BLOCKED, VoiceSessionState.STOPPED),
            VoiceSessionState.BLOCKED to setOf(VoiceSessionState.STARTING, VoiceSessionState.STOPPED)
        )
    }
}
