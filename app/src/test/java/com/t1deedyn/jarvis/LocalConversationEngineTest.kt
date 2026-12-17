package com.t1deedyn.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalConversationEngineTest {

    private val engine = LocalConversationEngine()

    @Test
    fun repeatsLastSavedAnswer() {
        val answer = engine.reply("Повтори последнее", emptyList(), listOf("Привет" to "Здравствуйте"))
        assertEquals("Здравствуйте", answer)
    }

    @Test
    fun reportsSavedFacts() {
        val answer = engine.reply("Что ты обо мне помнишь", listOf("Пользователь изучает Kotlin"), emptyList())
        assertTrue(answer.contains("Пользователь изучает Kotlin"))
    }

    @Test
    fun findsRelatedNote() {
        val answer = engine.reply("Что известно про Kotlin", listOf("Пользователь изучает Kotlin"), emptyList())
        assertTrue(answer.contains("Kotlin"))
    }

    @Test
    fun answersIdentityQuestionLocally() {
        val answer = engine.reply("Как тебя зовут", emptyList(), emptyList())
        assertTrue(answer.contains("J.A.R.V.I.S."))
    }

    @Test
    fun clearlyExplainsLocalLimitations() {
        val answer = engine.reply("Расскажи про квантовую хромодинамику", emptyList(), emptyList())
        assertTrue(answer.contains("свободные вопросы"))
        assertTrue(answer.contains("языковой модели"))
    }
}
