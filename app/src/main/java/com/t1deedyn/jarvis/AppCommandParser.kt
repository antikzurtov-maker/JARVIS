package com.t1deedyn.jarvis

/**
 * Deterministic intent parser for phone navigation commands.
 * It deliberately does not execute actions; resolution and execution belong to the command dispatcher.
 */
sealed class AppCommand {
    data class OpenApp(val query: String) : AppCommand()
    data class CloseApp(val query: String) : AppCommand()
    data object GoHome : AppCommand()
    data object GoBack : AppCommand()
}

object AppCommandParser {
    private val openPrefixes = listOf(
        "открой приложение ", "запусти приложение ", "перейди в приложение ",
        "переключись на ", "перейди в ", "открой ", "запусти ", "включи "
    )
    private val closePrefixes = listOf(
        "закрой приложение ", "закрой ", "выйди из приложения ", "выйди из ",
        "закрыть приложение ", "закрыть "
    )
    private val homePhrases = setOf("на главный экран", "домой", "сверни приложение", "сверни все")
    private val backPhrases = setOf("назад", "вернись назад", "шаг назад", "вернись")

    fun parse(raw: String): AppCommand? {
        val command = normalize(raw)
            .replace(Regex("^(джарвис|jarvis)\\s*"), "")
            .trim()
        if (command.isBlank()) return null
        if (command in homePhrases) return AppCommand.GoHome
        if (command in backPhrases) return AppCommand.GoBack

        val closePrefix = closePrefixes.firstOrNull(command::startsWith)
        if (closePrefix != null) {
            val query = command.removePrefix(closePrefix).trim()
            return query.takeIf(String::isNotBlank)?.let(AppCommand::CloseApp)
        }

        val openPrefix = openPrefixes.firstOrNull(command::startsWith)
        if (openPrefix != null) {
            val query = command.removePrefix(openPrefix).trim()
            return query.takeIf(String::isNotBlank)?.let(AppCommand::OpenApp)
        }
        return null
    }

    fun normalize(value: String): String = value.lowercase(java.util.Locale("ru", "RU"))
        .replace("ё", "е")
        .replace(Regex("[,!?]+"), " ")
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
