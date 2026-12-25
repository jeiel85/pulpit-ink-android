package io.pulpit.ink.data.api

import java.io.File

/**
 * Common abstraction for Speech-To-Text transcribers.
 */
interface SpeechToTextEngine {
    /**
     * Transcribe an audio file into text.
     *
     * @param audioFile The local file containing the recording.
     * @param modelKey The key of the model config selected.
     * @param language Whisper language code ("ko", "en", … or "auto").
     * @param initialPrompt Optional context words that bias recognition; null for none.
     * @param onInferenceProgress Optional callback invoked with 0..100 percent
     *   updates while the engine is running its inner inference loop. May be
     *   invoked from a non-UI thread; implementations must be cheap.
     * @return The recognized segments in order, each with its real position in the
     *   recording. Empty when no speech was recognized.
     */
    suspend fun transcribe(
        audioFile: File,
        modelKey: String,
        language: String,
        initialPrompt: String? = null,
        onInferenceProgress: ((Int) -> Unit)? = null
    ): List<TimedText>
}
