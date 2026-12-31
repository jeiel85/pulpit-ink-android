package io.pulpit.ink.data.api

import android.content.Context
import java.util.Locale

/** User-facing transcription options and how they map onto Whisper parameters. */
object WhisperOptions {
    const val PREFS = "whisper_prefs"
    const val PREF_LANGUAGE = "transcription_language"

    /** Follow the device language (the behaviour before the setting existed). */
    const val LANGUAGE_DEVICE = "device"
    const val LANGUAGE_KOREAN = "ko"
    const val LANGUAGE_ENGLISH = "en"
    /** Let Whisper detect the spoken language. */
    const val LANGUAGE_AUTO = "auto"

    val languageSettings = listOf(LANGUAGE_DEVICE, LANGUAGE_KOREAN, LANGUAGE_ENGLISH, LANGUAGE_AUTO)

    private const val MAX_PROMPT_CHARS = 200

    /** The language code handed to Whisper for a stored [setting]. */
    fun whisperLanguage(
        setting: String?,
        deviceLanguage: String = Locale.getDefault().language
    ): String = when (setting) {
        LANGUAGE_KOREAN, LANGUAGE_ENGLISH, LANGUAGE_AUTO -> setting
        else -> deviceLanguage.ifBlank { LANGUAGE_AUTO }
    }

    fun languageSetting(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PREF_LANGUAGE, LANGUAGE_DEVICE) ?: LANGUAGE_DEVICE

    fun whisperLanguage(context: Context): String = whisperLanguage(languageSetting(context))

    /**
     * Turn the "core theme" the user typed before recording into Whisper's initial
     * prompt, which biases recognition toward those words. Returns null when there is
     * nothing usable.
     */
    fun initialPrompt(topicHint: String?): String? {
        if (topicHint == null) return null
        // The JNI layer reads Modified UTF-8; characters outside the BMP (emoji) would
        // reach Whisper as surrogate bytes, so they are dropped.
        val cleaned = topicHint
            .filterNot { it.isSurrogate() }
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.take(MAX_PROMPT_CHARS).trim().ifEmpty { null }
    }

    /**
     * The model to use. Until one is chosen it is the standard model, so that downloading
     * another never changes which one transcribes; without it, any model that is there.
     */
    fun modelKey(chosen: String?, installed: Set<String>): String =
        chosen ?: if (installed.isEmpty() || "base" in installed) "base" else installed.first()
}
