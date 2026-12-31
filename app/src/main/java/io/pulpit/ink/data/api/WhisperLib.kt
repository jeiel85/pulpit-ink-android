package io.pulpit.ink.data.api

import android.util.Log

/**
 * JNI bindings for Whisper.cpp native library.
 */
object WhisperLib {
    private const val TAG = "WhisperLib"
    
    /**
     * Flag indicating whether the native C++ library was loaded successfully.
     */
    var isLibraryLoaded = false
        private set

    init {
        try {
            System.loadLibrary("whisper")
            isLibraryLoaded = true
            Log.i(TAG, "Successfully loaded native whisper library")
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Native whisper library (libwhisper.so) not found. On-device transcription is unavailable: ${e.message}")
        }
    }

    /**
     * Initialize the Whisper context using the local GGML model file.
     *
     * @param modelPath Absolute path to the model file (e.g. ggml-base.bin).
     * @return Memory address pointer of the native whisper_context, or 0 if failed.
     */
    external fun initContext(modelPath: String): Long

    /**
     * Release the allocated native Whisper context.
     *
     * @param contextPtr Pointer to the native whisper_context.
     */
    external fun freeContext(contextPtr: Long)

    /**
     * Transcribe raw 16kHz mono float PCM audio data.
     *
     * @param contextPtr Pointer to the native whisper_context.
     * @param pcmData Raw PCM audio samples (16000Hz mono).
     * @param language ISO language code (e.g. "ko", "en", "auto").
     * @param progressCallback Optional callback invoked from native code with the
     *   current Whisper inference progress (0..100). May be `null`.
     * @return Transcribed raw text segment.
     */
    external fun transcribeAudio(
        contextPtr: Long,
        pcmData: FloatArray,
        language: String,
        progressCallback: ProgressCallback?
    ): String

    /**
     * Transcribe raw 16kHz mono float PCM audio and return every Whisper segment
     * with its timing.
     *
     * @param initialPrompt Optional text Whisper treats as preceding context (names,
     *   topic words). `null` or empty for none.
     * @return UTF-8 bytes, one line per segment: `<t0>\t<t1>\t<text>\n`, with t0/t1 in
     *   centiseconds from the start of [pcmData]; empty when no speech was recognized,
     *   `null` when inference failed. Prefer [transcribeTimed].
     */
    external fun transcribeSegments(
        contextPtr: Long,
        pcmData: FloatArray,
        language: String,
        initialPrompt: String?,
        progressCallback: ProgressCallback?
    ): ByteArray?

    /**
     * [transcribeSegments], decoded.
     *
     * @param offsetSec where [pcmData] starts within the whole recording; added to every
     *   segment time.
     * @throws IllegalStateException when native inference fails.
     */
    fun transcribeTimed(
        contextPtr: Long,
        pcmData: FloatArray,
        language: String,
        initialPrompt: String?,
        offsetSec: Double,
        progressCallback: ProgressCallback?
    ): List<TimedText> {
        val raw = transcribeSegments(contextPtr, pcmData, language, initialPrompt, progressCallback)
            ?: throw IllegalStateException("Whisper inference failed")
        return WhisperSegments.parse(raw, offsetSec)
    }

    /**
     * Progress sink implemented by Kotlin and called from the JNI layer during
     * Whisper inference. Implementations must be cheap and thread-safe — the
     * callback fires on a native worker thread that is attached to the JVM
     * only for the duration of the call.
     */
    interface ProgressCallback {
        fun onProgress(percent: Int)

        /** Segments decoded since the last call, in the [transcribeSegments] line format. */
        fun onSegments(lines: ByteArray) {}

        /** Asked several times a second; answering true stops the inference. */
        fun isCancelled(): Boolean = false
    }
}
