package com.t1deedyn.jarvis

import java.util.Locale

/**
 * Deterministic on-device conversation fallback.
 * It never sends user text or saved notes to a remote service.
 */
class LocalConversationEngine {

    fun reply(
        rawText: String,
        memory: List<String>,
        history: List<Pair<String, String>>
    ): String {
        val text = normalize(rawText)
        if (text.isBlank()) return "Я не расслышал запрос. Повтори его, пожалуйста."

        return when {
            containsAny(text, "повтори ответ", "что ты сказал", "повтори последнее") ->
                history.lastOrNull()?.second ?: "Пока нечего повторять. Мы ещё не сохраняли предыдущие ответы."

            containsAny(text, "о чем мы говорили", "что обсуждали", "напомни разговор") ->
                history.takeLast(3).takeIf { it.isNotEmpty() }?.joinToString(". ") { "Ты: ${it.first}. Я: ${it.second}" }
                    ?: "История пока пуста."

            containsAny(text, "что ты знаешь обо мне", "что ты обо мне помнишь", "какие факты обо мне") ->
                memory.takeLast(10).takeIf { it.isNotEmpty() }?.joinToString(". ", prefix = "Вот что сохранено: ")
                    ?: "Ты пока не сохранял сведения о себе. Можешь сказать: «Запомни ...»."

            containsAny(text, "спасибо", "благодарю") ->
                listOf(
                    "Всегда пожалуйста. Рад, что пригодился. Что дальше?",
                    "Обращайся. Для этого я и установлен, а не просто красиво вращаю реактор.",
                    "Пожалуйста. Ещё одна успешно закрытая задача."
                )[text.hashCode().toUInt().toLong().rem(3L).toInt()]

            containsAny(text, "ты здесь", "ты работаешь", "джарвис") ->
                "На связи. Микрофон слушает, процессор не паникует. Что поручишь?"

            containsAny(text, "как тебя зовут", "кто ты", "представься") ->
                "Я J.A.R.V.I.S., локальный голосовой помощник для Android. Я могу выполнять команды телефона и работать с сохранённой памятью."

            containsAny(text, "что ты умеешь", "какие у тебя функции", "список команд") ->
                "Я умею открывать приложения, сообщать дату и время, получать погоду, ставить таймер и будильник, считать выражения, открывать навигацию и музыкальный поиск, а также сохранять заметки."

            containsAny(text, "ты умный", "ты настоящий искусственный интеллект", "ты ии") ->
                "Скажем так: с таймерами и приложениями я на ты, а философские споры пока тренирую. Я работаю локально, без облачной языковой модели."

            containsAny(text, "запомни", "сохрани") ->
                "Я могу сохранить заметку. Начни фразу словами «Запомни», затем произнеси сам факт."

            else -> findRelatedMemory(text, memory)
                ?: contextualReply(text, history)
        }
    }

    private fun findRelatedMemory(text: String, memory: List<String>): String? {
        val terms = text.split(' ').filter { it.length >= 4 }.toSet()
        if (terms.isEmpty()) return null
        val matches = memory.mapNotNull { note ->
            val noteTerms = normalize(note).split(' ').toSet()
            val score = terms.count { it in noteTerms }
            if (score > 0) score to note else null
        }.sortedByDescending { it.first }.take(3).map { it.second }
        return matches.takeIf { it.isNotEmpty() }
            ?.joinToString(". ", prefix = "Нашёл похожие заметки: ")
    }

    private fun contextualReply(text: String, history: List<Pair<String, String>>): String {
        val previous = history.lastOrNull()
        if (previous != null && containsAny(text, "а подробнее", "расскажи подробнее", "продолжи", "и дальше")) {
            return "Могу продолжить тему «${previous.first}», но моих локальных знаний пока недостаточно для развёрнутого объяснения. Уточни, какую часть раскрыть."
        }
        return "Интересный вопрос. Я могу поддержать свободные вопросы в рамках локальных сценариев, но без языковой модели не умею надёжно отвечать на любую тему и не хочу выдумывать факты. Зато могу выполнить команду телефона, поискать заметку или помочь уточнить запрос."
    }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text.contains(normalize(it)) }

    private fun normalize(value: String): String =
        value.lowercase(Locale("ru", "RU"))
            .replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
