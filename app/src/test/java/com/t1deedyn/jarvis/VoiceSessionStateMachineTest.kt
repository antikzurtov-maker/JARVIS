package com.t1deedyn.jarvis

import org.junit.Assert.*
import org.junit.Test

class VoiceSessionStateMachineTest {
    @Test fun followsNormalCommandCycle() {
        val machine = VoiceSessionStateMachine()
        assertTrue(machine.transitionTo(VoiceSessionState.STARTING))
        assertTrue(machine.transitionTo(VoiceSessionState.MODEL_LOADING))
        assertTrue(machine.transitionTo(VoiceSessionState.WAKE_LISTENING))
        assertTrue(machine.transitionTo(VoiceSessionState.COMMAND_LISTENING))
        assertTrue(machine.transitionTo(VoiceSessionState.PROCESSING))
        assertTrue(machine.transitionTo(VoiceSessionState.SPEAKING))
        assertTrue(machine.transitionTo(VoiceSessionState.WAKE_LISTENING))
    }

    @Test fun rejectsImpossibleTransition() {
        val machine = VoiceSessionStateMachine()
        assertFalse(machine.transitionTo(VoiceSessionState.SPEAKING))
        assertEquals(VoiceSessionState.STOPPED, machine.state)
    }

    @Test fun errorsCanRecoverOrStop() {
        val machine = VoiceSessionStateMachine(VoiceSessionState.WAKE_LISTENING)
        assertTrue(machine.transitionTo(VoiceSessionState.RECOVERING))
        assertTrue(machine.transitionTo(VoiceSessionState.WAKE_LISTENING))
        machine.block()
        assertEquals(VoiceSessionState.BLOCKED, machine.state)
        assertTrue(machine.transitionTo(VoiceSessionState.STARTING))
    }

    @Test fun stopAlwaysReturnsToStopped() {
        val machine = VoiceSessionStateMachine(VoiceSessionState.SPEAKING)
        machine.stop()
        assertEquals(VoiceSessionState.STOPPED, machine.state)
    }
}
