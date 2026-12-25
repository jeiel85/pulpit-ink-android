package io.pulpit.ink.data.api

import android.content.Context
import android.util.Log

/**
 * Resolves the on-device SpeechToTextEngine, after checking that the native library
 * is loaded and the model is installed. Transcription never leaves the device.
 */
object SpeechToTextEngineFactory {
    private const val TAG = "STTEngineFactory"

    /**
     * Return the offline engine, or throw when the native library or the model is
     * missing. There is no online fallback.
     */
    fun getEngine(context: Context, modelKey: String): SpeechToTextEngine {
        val config = WhisperModelConfig.fromKey(modelKey)
        val modelManager = WhisperModelManager(context)
        if (!WhisperLib.isLibraryLoaded) {
            throw IllegalStateException(
                "Whisper native library (libwhisper.so) failed to load — offline transcription unavailable."
            )
        }
        if (!modelManager.isModelDownloaded(config)) {
            throw IllegalStateException(
                "Whisper model '$modelKey' is not installed. Download it from settings first."
            )
        }
        Log.i(TAG, "Resolved offline engine with model '$modelKey'.")
        return OfflineWhisperEngine(context)
    }
}
