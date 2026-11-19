package com.hapuya.android.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * The app's languages (CLAUDE.md: EN, ES LatAm, FR, PT Brazil, ZH Simplified and
 * Traditional). The English text is the key; a missing translation shows English.
 * Hapuya's own rules understand English commands; other languages go to the on-phone AI.
 */
object I18n {
    data class Language(val tag: String, val label: String)

    val LANGUAGES = listOf(
        Language("", "Phone's language"),
        Language("en", "English"),
        Language("es", "Español"),
        Language("fr", "Français"),
        Language("pt", "Português (Brasil)"),
        Language("zh-Hans", "中文（简体）"),
        Language("zh-Hant", "中文（繁體）"),
    )

    /** The language in use: "en", "es", "fr", "pt", "zh-Hans" or "zh-Hant". */
    var lang by mutableStateOf("en")
        private set

    /** [choice] is the user's setting: "" follows the phone. */
    fun apply(choice: String, phone: Locale = Locale.getDefault()) {
        lang = when {
            choice.isNotEmpty() -> choice
            phone.language == "zh" -> if (phone.script == "Hant" || phone.country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
            phone.language in setOf("es", "fr", "pt") -> phone.language
            else -> "en"
        }
    }

    val locale: Locale get() = when (lang) {
        "es" -> Locale.forLanguageTag("es-419")
        "fr" -> Locale.FRENCH
        "pt" -> Locale.forLanguageTag("pt-BR")
        "zh-Hans" -> Locale.SIMPLIFIED_CHINESE
        "zh-Hant" -> Locale.TRADITIONAL_CHINESE
        else -> Locale.ENGLISH
    }

    val english get() = lang == "en"
}

/** Translates [s] (its English text) into the current language. */
fun t(s: String): String = Strings.TABLE[I18n.lang]?.get(s) ?: s
