package com.t1deedyn.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JarvisSkillRegistryTest {
    private val registry = JarvisSkillRegistry()

    @Test
    fun recognizesGreeting() {
        assertEquals("Здравствуйте. Джарвис к вашим услугам.", registry.execute("Привет", "привет"))
    }

    @Test
    fun calculatesExpression() {
        assertEquals("Получается 100.0.", registry.execute("Посчитай 25 умножить на 4", "посчитай 25 умножить на 4"))
    }

    @Test
    fun reportsDate() {
        val result = registry.execute("Какая сегодня дата", "какая сегодня дата")
        assertEquals(true, result?.startsWith("Сегодня "))
    }

    @Test
    fun exposesUniqueSkillIdsAndDescriptions() {
        val skills = registry.availableSkills
        assertEquals(skills.size, skills.map { it.id }.toSet().size)
        assertEquals(skills.size, skills.count { it.description.isNotBlank() })
    }

    @Test
    fun leavesUnknownRequestsForOtherHandlers() {
        assertNull(registry.execute("Расскажи о космосе", "расскажи о космосе"))
    }
}
