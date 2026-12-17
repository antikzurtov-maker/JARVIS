package com.t1deedyn.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppCommandParserTest {
    @Test fun parsesWakeWordAndOpenCommand() {
        assertEquals(AppCommand.OpenApp("whatsapp"), AppCommandParser.parse("Джарвис, открой WhatsApp"))
    }

    @Test fun parsesSwitchCommand() {
        assertEquals(AppCommand.OpenApp("telegram"), AppCommandParser.parse("Перейди в Telegram"))
    }

    @Test fun parsesCloseCommandWithoutClaimingForceStop() {
        assertEquals(AppCommand.CloseApp("telegram"), AppCommandParser.parse("Закрой Telegram"))
    }

    @Test fun parsesExitCommand() {
        assertEquals(AppCommand.CloseApp("whatsapp"), AppCommandParser.parse("Выйди из WhatsApp"))
    }

    @Test fun parsesHomeAndBack() {
        assertEquals(AppCommand.GoHome, AppCommandParser.parse("Домой"))
        assertEquals(AppCommand.GoBack, AppCommandParser.parse("Вернись назад"))
    }

    @Test fun ignoresUnrelatedConversation() {
        assertNull(AppCommandParser.parse("Расскажи мне интересный факт"))
    }
}
