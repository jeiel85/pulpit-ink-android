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
     * @param onChunk Optional; receives each slice of 16 kHz mono audio and where it starts
     *   (seconds) just before that slice is transcribed.
     * @param onSegments Optional; receives segments as soon as they are recognized, with
     *   their positions in the whole recording. They are provisional: the returned list is
     *   the result.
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
        onChunk: ((pcm: FloatArray, startSec: Double) -> Unit)? = null,
        onSegments: ((List<TimedText>) -> Unit)? = null,
        onInferenceProgress: ((Int) -> Unit)? = null
    ): List<TimedText>
}
