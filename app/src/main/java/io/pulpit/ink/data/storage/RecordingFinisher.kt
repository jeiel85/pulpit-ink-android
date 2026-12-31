package io.pulpit.ink.data.storage

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.abs

/** 마친 녹음, 또는 앱이 꺼져 도중에 남은 녹음을 들을 수 있는 파일로 마무리한다. */
object RecordingFinisher {
    private const val TAG = "RecordingFinisher"

    /** [replaced]는 [file]로 바뀐 원본. 새 자리를 목록에 적은 뒤에 [dropSource]로 지운다. */
    class Finished(val file: File, val seconds: Double, private val replaced: File? = null) {
        fun dropSource() { if (replaced?.delete() == false) Log.w(TAG, "Could not remove ${replaced.name}") }
    }

    /**
     * 이어 쓴 `.aac`를 다시 누르지 않고 `.m4a`에 옮겨 담아 앞뒤로 빨리 넘길 수 있게 한다.
     * 옮긴 것이 원본과 길이가 다르거나 옮기지 못하면 원본을 그대로 쓴다. 원본은 지우지 않는다.
     * 새 자리를 목록에 적기 전에 지우면, 그 사이 앱이 꺼졌을 때 목록이 없는 파일을 가리키게 된다.
     */
    fun finish(source: File, expectedSec: Double): Finished? {
        if (!source.isFile || source.length() < 64) return null
        if (source.extension == "wav") repairWav(source)
        if (source.extension != "aac") return Finished(source, length(source) ?: expectedSec)
        val target = File(source.parentFile, source.nameWithoutExtension + ".m4a")
        val moved = try { remux(source, target) } catch (e: Exception) { Log.w(TAG, "Keeping ${source.name} as it is", e); null }
        val made = if (moved != null) length(target) else null
        if (moved != null && made != null && abs(made - moved) <= 1.0 + moved * 0.01) {
            return Finished(target, made, source)
        }
        Log.w(TAG, "Keeping ${source.name}: wrote ${moved}s, read back ${made}s")
        target.delete()
        return Finished(source, moved ?: length(source) ?: expectedSec)
    }

    /**
     * 옮겨 담은 길이(초). 소리가 한 조각도 없으면 null.
     * ADTS 머리말은 우리가 쓴 것이라 직접 읽는다. 기기의 추출기에 맡기면 조각의 설정 값(csd-0)을 빼먹는 기기가 있어
     * 묶은 파일이 열리지 않는다(레노버 TB320FC에서 확인).
     */
    internal fun remux(source: File, target: File): Double? {
        var to: MediaMuxer? = null
        try {
            BufferedInputStream(FileInputStream(source), 256 * 1024).use { from ->
                val head = ByteArray(7); var body = ByteArray(2048); val info = MediaCodec.BufferInfo(); var frames = 0L; var rate = 0; var out = 0
                while (readFully(from, head, 7)) {
                    if (head[0] != 0xFF.toByte() || head[1].toInt() and 0xF6 != 0xF0) break
                    val more = if (head[1].toInt() and 1 == 0) 2 else 0
                    val size = ((head[3].toInt() and 3 shl 11) or (head[4].toInt() and 255 shl 3) or (head[5].toInt() and 255 shr 5)) - 7
                    if (size <= more) break
                    if (body.size < size) body = ByteArray(size)
                    // 앱이 꺼지면서 반만 적힌 마지막 조각은 버린다.
                    if (!readFully(from, body, size)) break
                    if (to == null) {
                        val kind = (head[2].toInt() and 255 shr 6) + 1; val index = head[2].toInt() and 0x3C shr 2; val channels = (head[2].toInt() and 1 shl 2) or (head[3].toInt() and 255 shr 6)
                        rate = RATES.getOrNull(index) ?: return null
                        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels)
                        format.setInteger(MediaFormat.KEY_AAC_PROFILE, kind)
                        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
                        format.setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf((kind shl 3 or (index shr 1)).toByte(), (index and 1 shl 7 or (channels shl 3)).toByte())))
                        to = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        out = to!!.addTrack(format); to!!.start()
                    }
                    info.set(more, size - more, frames * 1024 * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    to!!.writeSampleData(out, ByteBuffer.wrap(body), info); frames++
                }
                val made = to ?: return null
                made.stop()
                return frames * 1024.0 / rate
            }
        } finally {
            try { to?.release() } catch (e: Exception) { Log.w(TAG, "Muxer release failed", e) }
        }
    }

    private val RATES = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000)

    private fun readFully(from: InputStream, into: ByteArray, count: Int): Boolean {
        var done = 0
        while (done < count) { val n = from.read(into, done, count - done); if (n < 0) return false; done += n }
        return true
    }

    fun length(file: File): Double? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }?.let { it / 1000.0 }
        } catch (e: Exception) { null } finally { try { reader.release() } catch (_: Exception) {} }
    }

    /** 1.8.5까지의 '녹음하면서 받아 적기'는 WAV로 받았고, 도중에 꺼지면 머리말의 길이가 0으로 남았다. */
    internal fun repairWav(file: File) {
        if (file.length() <= 44) return
        RandomAccessFile(file, "rw").use { f ->
            fun int(at: Long): Int { f.seek(at); return Integer.reverseBytes(f.readInt()) }
            if (int(40) != 0) return
            val size = (file.length() - 44).toInt()
            f.seek(4); f.writeInt(Integer.reverseBytes(size + 36)); f.seek(40); f.writeInt(Integer.reverseBytes(size))
        }
    }
}
