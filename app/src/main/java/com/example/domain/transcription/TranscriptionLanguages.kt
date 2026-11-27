package com.example.domain.transcription

import java.util.Locale

data class SupportedLanguage(
    val code: String,
    val displayName: String,
    val isRtl: Boolean = false
)

object TranscriptionLanguages {
    const val AUTO_DETECT_CODE = "auto"
    const val LOW_CONFIDENCE_THRESHOLD = 0.65f

    val SUPPORTED_LANGUAGES: List<SupportedLanguage> = listOf(
        SupportedLanguage(AUTO_DETECT_CODE, "Auto-detect", isRtl = false),
        SupportedLanguage("en", "English", isRtl = false),
        SupportedLanguage("es", "Spanish", isRtl = false),
        SupportedLanguage("fr", "French", isRtl = false),
        SupportedLanguage("de", "German", isRtl = false),
        SupportedLanguage("pt", "Portuguese", isRtl = false),
        SupportedLanguage("it", "Italian", isRtl = false),
        SupportedLanguage("nl", "Dutch", isRtl = false),
        SupportedLanguage("pl", "Polish", isRtl = false),
        SupportedLanguage("ru", "Russian", isRtl = false),
        SupportedLanguage("tr", "Turkish", isRtl = false),
        SupportedLanguage("ar", "Arabic", isRtl = true),
        SupportedLanguage("he", "Hebrew", isRtl = true),
        SupportedLanguage("fa", "Persian", isRtl = true),
        SupportedLanguage("ur", "Urdu", isRtl = true),
        SupportedLanguage("hi", "Hindi", isRtl = false),
        SupportedLanguage("id", "Indonesian", isRtl = false),
        SupportedLanguage("ja", "Japanese", isRtl = false),
        SupportedLanguage("ko", "Korean", isRtl = false),
        SupportedLanguage("zh", "Chinese", isRtl = false)
    )

    private val rtlCodes = SUPPORTED_LANGUAGES.filter { it.isRtl }.map { it.code }.toSet()

    fun findByCode(code: String?): SupportedLanguage? {
        val norm = normalizeCode(code)
        return SUPPORTED_LANGUAGES.find { it.code == norm }
    }

    fun displayNameFor(code: String?): String {
        val norm = normalizeCode(code)
        if (norm.isBlank() || norm == AUTO_DETECT_CODE) return "Auto-detect"
        return findByCode(norm)?.displayName ?: norm.uppercase(Locale.US)
    }

    fun normalizeCode(code: String?): String {
        val clean = code?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isBlank() || clean == AUTO_DETECT_CODE) return AUTO_DETECT_CODE
        val primary = clean.substringBefore('-').substringBefore('_')
        return if (primary == "iw") "he" else primary
    }

    fun isRtlLanguage(code: String?): Boolean {
        val norm = normalizeCode(code)
        return norm in rtlCodes
    }

    fun containsRtlText(text: String): Boolean {
        for (ch in text) {
            val dir = Character.getDirectionality(ch)
            if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
                dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC ||
                dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING ||
                dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE
            ) {
                return true
            }
        }
        return false
    }
}
