package com.nightlyfox.ps5

import java.util.Locale

/** Tiny two-language helper (English / Russian): every visible string is written as `L.tr("English", "Русский")`. */
object L {
    const val EN = "en"
    const val RU = "ru"

    @Volatile
    var lang: String = EN

    val isRussian: Boolean get() = lang == RU

    fun tr(en: String, ru: String): String = if (lang == RU) ru else en

    /** Language used when the person has not picked one: Russian on Russian devices, English otherwise. */
    fun systemDefault(): String = if (Locale.getDefault().language == "ru") RU else EN

    fun sanitize(value: String?): String = if (value == RU) RU else if (value == EN) EN else systemDefault()
}
