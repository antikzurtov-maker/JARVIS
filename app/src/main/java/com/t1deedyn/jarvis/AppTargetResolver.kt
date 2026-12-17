package com.t1deedyn.jarvis

/** Stable aliases for common apps; package lookup remains verified at runtime. */
object AppTargetResolver {
    private val aliases = mapOf(
        "телега" to "telegram", "тг" to "telegram", "телеграм" to "telegram",
        "телеграмм" to "telegram", "telegram" to "telegram",
        "ватсап" to "whatsapp", "вотсап" to "whatsapp", "вацап" to "whatsapp",
        "whatsapp" to "whatsapp", "ватсап бизнес" to "whatsapp business",
        "whatsapp business" to "whatsapp business",
        "тик ток" to "tiktok", "тикток" to "tiktok", "tiktok" to "tiktok",
        "инста" to "instagram", "инстаграм" to "instagram", "instagram" to "instagram"
    )

    private val packageNames = mapOf(
        "telegram" to listOf("org.telegram.messenger"),
        "whatsapp" to listOf("com.whatsapp"),
        "whatsapp business" to listOf("com.whatsapp.w4b"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "instagram" to listOf("com.instagram.android")
    )

    fun canonicalName(query: String): String {
        val normalized = AppCommandParser.normalize(query)
        return aliases[normalized] ?: normalized
    }

    fun packageCandidates(query: String): List<String> = packageNames[canonicalName(query)].orEmpty()
}
