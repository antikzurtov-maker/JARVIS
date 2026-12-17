package com.t1deedyn.jarvis

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class JarvisSkillContext(
    val rawText: String,
    val normalizedText: String
)

interface JarvisSkill {
    val id: String
    fun execute(context: JarvisSkillContext): String?
}

/**
 * Ordered registry for deterministic, on-device command skills.
 * A null result means that the skill did not claim the request.
 */
class JarvisSkillRegistry(
    private val skills: List<JarvisSkill> = defaultSkills()
) {
    fun execute(rawText: String, normalizedText: String): String? {
        val context = JarvisSkillContext(rawText, normalizedText)
        return skills.firstNotNullOfOrNull { it.execute(context) }
    }

    companion object {
        fun defaultSkills(): List<JarvisSkill> = listOf(
            GreetingSkill(),
            DateTimeSkill(),
            CalculatorSkill(),
            IdentitySkill(),
            HelpSkill()
        )
    }
}

private class GreetingSkill : JarvisSkill {
    override val id = "greeting"

    override fun execute(context: JarvisSkillContext): String? {
        val text = context.normalizedText
        return if (listOf("привет", "здравствуй", "добрый день", "доброе утро", "добрый вечер").any(text::contains)) {
            "Здравствуйте. Джарвис к вашим услугам."
        } else null
    }
}

private class DateTimeSkill : JarvisSkill {
    override val id = "date_time"

    override fun execute(context: JarvisSkillContext): String? {
        val text = context.normalizedText
        return when {
            listOf("какая сегодня дата", "какое сегодня число", "какая дата", "сегодняшняя дата").any(text::contains) || text == "дата" ->
                "Сегодня ${SimpleDateFormat("d MMMM yyyy", Locale("ru", "RU")).format(Date())}."
            listOf("который час", "сколько сейчас", "время").any(text::contains) ->
                "Сейчас ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())}."
            else -> null
        }
    }
}

private class CalculatorSkill : JarvisSkill {
    override val id = "calculator"

    override fun execute(context: JarvisSkillContext): String? {
        val text = context.normalizedText
        val prefix = listOf("посчитай", "сколько будет", "вычисли").firstOrNull(text::contains) ?: return null
        val start = context.rawText.indexOf(prefix, ignoreCase = true)
        val expression = (if (start >= 0) context.rawText.substring(start + prefix.length) else "")
            .replace("умножить на", "*")
            .replace("разделить на", "/")
            .replace("плюс", "+")
            .replace("минус", "-")
            .replace(",", ".")
            .trim()
        if (expression.isBlank()) return "Назови выражение, которое нужно посчитать."
        val value = ExpressionCalculator.evaluate(expression)
        return if (value == null) "Не смог разобрать пример. Например: посчитай 25 умножить на 4."
        else "Получается ${value}."
    }
}

private class IdentitySkill : JarvisSkill {
    override val id = "identity"

    override fun execute(context: JarvisSkillContext): String? {
        val text = context.normalizedText
        return if (listOf("кто ты", "представься", "как тебя зовут").any(text::contains)) {
            "Я J.A.R.V.I.S., локальный голосовой помощник для Android. Я выполняю команды телефона и работаю с сохранённой памятью."
        } else null
    }
}

private class HelpSkill : JarvisSkill {
    override val id = "help"

    override fun execute(context: JarvisSkillContext): String? {
        val text = context.normalizedText
        return if (listOf("что умеешь", "твои функции", "список команд").any(text::contains)) {
            "Я умею открывать приложения, сообщать время и дату, получать погоду, запускать таймер и будильник, считать выражения, открывать навигацию и музыкальный поиск, а также сохранять заметки."
        } else null
    }
}
