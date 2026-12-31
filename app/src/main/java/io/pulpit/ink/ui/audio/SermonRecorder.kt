package io.pulpit.ink.ui.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 마이크 소리를 AAC로 눌러 `.aac`(ADTS) 파일에 바로바로 이어 쓴다.
 *
 * ADTS는 조각마다 머리말이 붙어 있어, 앱이 갑자기 꺼져도 그때까지 쓴 만큼은 그대로 들을 수 있다.
 * (MediaRecorder의 m4a는 마지막에 목차를 써야 해서, 도중에 꺼지면 파일 전체를 잃는다.)
 * 마이크나 인코더가 끊기면 파일을 연 채로 다시 잡고, 글로 옮기는 쪽의 잘못은 녹음에 닿지 않게 막는다.
 */
class SermonRecorder(
    private val onPcm: (samples: ShortArray, count: Int) -> Unit,
    private val onTrouble: (Trouble) -> Unit,
) {
    /** BROKEN은 되살리지 못해 더는 소리를 저장하지 않는다는 뜻이다. 받은 쪽이 [stop]으로 마무리한다. */
    enum class Trouble { MIC_LOST, MIC_BACK, STORAGE_FULL, BROKEN }

    @Volatile private var recording = false
    @Volatile private var record: AudioRecord? = null
    private var worker: Thread? = null
    @Volatile private var samples = 0L

    val seconds: Double get() = samples.toDouble() / RATE
    val sessionId: Int get() = record?.audioSessionId ?: 0

    /** 녹음을 시작한다. 마이크나 파일을 열 수 없으면 false이고 아무것도 남기지 않는다. */
    fun start(out: File): Boolean {
        if (recording) return false
        val mic = openMic() ?: return false
        val codec = try { openCodec() } catch (e: Exception) { Log.e(TAG, "AAC encoder unavailable", e); mic.release(); return false }
        val file = try { FileOutputStream(out) } catch (e: IOException) { Log.e(TAG, "Cannot open ${out.name}", e); mic.release(); codec.release(); return false }
        record = mic; samples = 0; recording = true
        worker = Thread({ loop(codec, file, out) }, "SermonRecorder").apply { priority = Thread.MAX_PRIORITY; start() }
        return true
    }

    /** 남은 소리까지 쓰고 닫는다. 녹음한 길이(초)를 돌려준다. */
    fun stop(): Double {
        if (!recording) return seconds
        recording = false
        try { worker?.join(6000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        worker = null
        return seconds
    }

    @SuppressLint("MissingPermission") // 부르는 쪽이 RECORD_AUDIO를 확인한다.
    private fun openMic(): AudioRecord? {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (least <= 0) return null
        return try {
            val mic = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least * 4, RATE * 2))
            if (mic.state != AudioRecord.STATE_INITIALIZED) { mic.release(); return null }
            mic.startRecording()
            if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) { mic.release(); return null }
            mic
        } catch (e: Exception) { Log.e(TAG, "Microphone unavailable", e); null }
    }

    private fun openCodec(): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 4)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try { codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start() } catch (e: Exception) { codec.release(); throw e }
        return codec
    }

    private fun loop(first: MediaCodec, file: FileOutputStream, path: File) {
        val chunk = ShortArray(CHUNK)
        val info = MediaCodec.BufferInfo()
        var codec = first
        var lost = false; var full = false; var checked = 0L; var failures = 0
        try {
            while (recording) {
                val mic = record
                val n = mic?.read(chunk, 0, chunk.size) ?: -1
                if (n <= 0) {
                    // 0은 잠깐 빈 것, 음수는 마이크를 놓친 것이다. 놓쳤으면 되찾을 때까지 다시 연다.
                    if (n == 0) continue
                    if (!lost) { lost = true; Log.w(TAG, "Microphone lost ($n)"); onTrouble(Trouble.MIC_LOST) }
                    try { mic?.release() } catch (_: Exception) {}
                    record = null
                    Thread.sleep(400)
                    record = openMic()
                    if (record != null) { lost = false; onTrouble(Trouble.MIC_BACK) }
                    continue
                }
                if (!full) try {
                    synthetic?.invoke(chunk, n)
                    encode(codec, info, file, chunk, n)
                    samples += n
                    if (samples - checked > RATE * 5L) {
                        checked = samples; failures = 0; file.fd.sync()
                        if (path.usableSpace < LEAST_FREE) throw IOException("storage almost full")
                    }
                } catch (e: IOException) {
                    full = true; Log.e(TAG, "Cannot keep writing", e); onTrouble(Trouble.STORAGE_FULL)
                } catch (e: IllegalStateException) {
                    // 인코더가 고장 나면(CodecException) 새로 열어 같은 파일에 이어 쓴다. 조각마다 머리말이 있어 이어 붙여도 된다.
                    if (++failures > MOST_FAILURES) throw e
                    Log.e(TAG, "Encoder failed; opening another", e)
                    try { codec.release() } catch (_: Exception) {}
                    codec = openCodec()
                }
                try { onPcm(chunk, n) } catch (t: Throwable) { Log.e(TAG, "Listener failed; recording goes on", t) }
            }
            try { finish(codec, info, file) } catch (e: Exception) { Log.e(TAG, "Could not flush the last frames", e) }
        } catch (t: Throwable) {
            Log.e(TAG, "Recording loop failed", t)
            onTrouble(Trouble.BROKEN)
        } finally {
            try { record?.stop() } catch (_: Exception) {}
            try { record?.release() } catch (_: Exception) {}
            record = null
            try { codec.stop() } catch (_: Exception) {}
            try { codec.release() } catch (_: Exception) {}
            try { file.fd.sync() } catch (_: IOException) {}
            try { file.close() } catch (_: IOException) {}
        }
    }

    private fun encode(codec: MediaCodec, info: MediaCodec.BufferInfo, file: FileOutputStream, pcm: ShortArray, count: Int) {
        var done = 0
        while (done < count) {
            val at = codec.dequeueInputBuffer(20_000)
            if (at >= 0) {
                val buffer = codec.getInputBuffer(at) ?: continue
                buffer.clear()
                val room = minOf(buffer.remaining() / 2, count - done)
                buffer.asShortBuffer().put(pcm, done, room)
                codec.queueInputBuffer(at, 0, room * 2, (samples + done) * 1_000_000L / RATE, 0)
                done += room
            }
            drain(codec, info, file, 0)
        }
    }

    private fun finish(codec: MediaCodec, info: MediaCodec.BufferInfo, file: FileOutputStream) {
        val at = codec.dequeueInputBuffer(200_000)
        if (at < 0) return
        codec.queueInputBuffer(at, 0, 0, samples * 1_000_000L / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        repeat(50) { drain(codec, info, file, 20_000); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return }
    }

    private fun drain(codec: MediaCodec, info: MediaCodec.BufferInfo, file: FileOutputStream, waitUs: Long) {
        while (true) {
            val at = codec.dequeueOutputBuffer(info, waitUs)
            if (at == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (at < 0) continue
            val buffer = codec.getOutputBuffer(at)
            if (buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val packet = ByteArray(7 + info.size)
                adts(packet, info.size)
                buffer.position(info.offset); buffer.get(packet, 7, info.size)
                file.write(packet)
            }
            codec.releaseOutputBuffer(at, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    companion object {
        private const val TAG = "SermonRecorder"
        const val RATE = 44_100
        private const val CHUNK = 2048
        private const val MOST_FAILURES = 5
        /** 이만큼 남으면 멈추고 저장한다. 마무리에 쓸 자리를 남겨 둔다. */
        const val LEAST_FREE = 80L * 1024 * 1024

        /** 디버그 빌드에서만 채운다. 마이크에서 읽은 소리를 저장하기 전에 만든 소리로 덮어써, 시험 녹음에 방 안의 소리가 남지 않게 한다. */
        @androidx.annotation.VisibleForTesting
        @Volatile internal var synthetic: ((ShortArray, Int) -> Unit)? = null

        /** 마이크 대신 [wave]의 소리를 실제 녹음과 같은 길로 눌러 [out]에 쓴다. */
        @androidx.annotation.VisibleForTesting
        internal fun encodeForTest(out: File, seconds: Int, wave: (Int) -> Short) {
            val recorder = SermonRecorder({ _, _ -> }, {})
            val codec = recorder.openCodec(); val info = MediaCodec.BufferInfo()
            FileOutputStream(out).use { file ->
                val chunk = ShortArray(CHUNK)
                while (recorder.samples < seconds.toLong() * RATE) {
                    for (i in chunk.indices) chunk[i] = wave(recorder.samples.toInt() + i)
                    recorder.encode(codec, info, file, chunk, chunk.size); recorder.samples += chunk.size
                }
                recorder.finish(codec, info, file)
            }
            codec.stop(); codec.release()
        }

        /** AAC-LC, 44.1kHz, 한 채널의 ADTS 머리말. */
        internal fun adts(packet: ByteArray, payload: Int) {
            val length = payload + 7; val rateIndex = 4; val channels = 1
            packet[0] = 0xFF.toByte(); packet[1] = 0xF1.toByte()
            packet[2] = ((1 shl 6) or (rateIndex shl 2) or (channels shr 2)).toByte()
            packet[3] = (((channels and 3) shl 6) or (length shr 11)).toByte()
            packet[4] = ((length shr 3) and 0xFF).toByte()
            packet[5] = (((length and 7) shl 5) or 0x1F).toByte()
            packet[6] = 0xFC.toByte()
        }
    }
}
