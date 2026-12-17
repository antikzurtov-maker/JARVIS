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
    @Test fun parsesAlternativeSwitchCommand() {
        assertEquals(AppCommand.OpenApp("инстаграм"), AppCommandParser.parse("Перейди на инстаграм, пожалуйста"))
    }
    @Test fun parsesCloseCommand() {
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
    @Test fun normalizesCommonAppAliases() {
        assertEquals("telegram", AppTargetResolver.canonicalName("телега"))
        assertEquals("whatsapp", AppTargetResolver.canonicalName("вотсап"))
        assertEquals("tiktok", AppTargetResolver.canonicalName("тикток"))
        assertEquals("instagram", AppTargetResolver.canonicalName("инста"))
    }
    @Test fun resolvesKnownPackageNames() {
        assertEquals(listOf("com.whatsapp"), AppTargetResolver.packageCandidates("ватсап"))
        assertEquals(listOf("com.instagram.android"), AppTargetResolver.packageCandidates("instagram"))
        assertEquals(listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), AppTargetResolver.packageCandidates("TikTok"))
    }
}
