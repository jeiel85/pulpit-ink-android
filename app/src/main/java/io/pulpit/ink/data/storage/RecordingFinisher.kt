package io.pulpit.ink.data.storage

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.abs

/** 마친 녹음, 또는 앱이 꺼져 도중에 남은 녹음을 들을 수 있는 파일로 마무리한다. */
object RecordingFinisher {
    private const val TAG = "RecordingFinisher"

    class Finished(val file: File, val seconds: Double)

    /**
     * 이어 쓴 `.aac`를 다시 누르지 않고 `.m4a`에 옮겨 담아 앞뒤로 빨리 넘길 수 있게 한다.
     * 옮긴 것이 원본과 길이가 다르거나 옮기지 못하면 원본을 그대로 쓴다. 원본은 확인이 끝난 뒤에만 지운다.
     */
    fun finish(source: File, expectedSec: Double): Finished? {
        if (!source.isFile || source.length() < 64) return null
        if (source.extension == "wav") repairWav(source)
        if (source.extension != "aac") return Finished(source, length(source) ?: expectedSec)
        val target = File(source.parentFile, source.nameWithoutExtension + ".m4a")
        val moved = try { remux(source, target) } catch (e: Exception) { Log.w(TAG, "Keeping ${source.name} as it is", e); null }
        val made = if (moved != null) length(target) else null
        if (moved != null && made != null && abs(made - moved) <= 1.0 + moved * 0.01) {
            if (!source.delete()) Log.w(TAG, "Could not remove ${source.name}")
            return Finished(target, made)
        }
        target.delete()
        return Finished(source, moved ?: length(source) ?: expectedSec)
    }

    /** 옮겨 담은 길이(초). 소리가 한 조각도 없으면 null. */
    private fun remux(source: File, target: File): Double? {
        val from = MediaExtractor()
        var to: MediaMuxer? = null
        try {
            from.setDataSource(source.absolutePath)
            val track = (0 until from.trackCount).firstOrNull { from.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            from.selectTrack(track)
            val format = from.getTrackFormat(track)
            val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            to = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val out = to.addTrack(format)
            to.start()
            val buffer = ByteBuffer.allocate(64 * 1024); val info = MediaCodec.BufferInfo(); var frames = 0L
            while (true) {
                val n = from.readSampleData(buffer, 0)
                if (n < 0) break
                // 끊긴 자리의 깨진 조각이 섞여도 시각이 거꾸로 가지 않게 조각 수로 센다.
                info.set(0, n, frames * 1024 * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                to.writeSampleData(out, buffer, info); frames++
                from.advance()
            }
            if (frames == 0L) return null
            to.stop()
            return frames * 1024.0 / rate
        } finally {
            from.release()
            try { to?.release() } catch (e: Exception) { Log.w(TAG, "Muxer release failed", e) }
        }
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
