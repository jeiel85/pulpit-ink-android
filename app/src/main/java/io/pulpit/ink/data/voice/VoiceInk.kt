package io.pulpit.ink.data.voice

import java.io.File
import java.io.IOException
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 목소리의 결. 0.05초마다 세기·높낮이·밝기를 한 바이트씩 적은 것으로, 화면의 붓줄은 모두 이것으로 긋는다.
 * 한 시간에 216KB쯤이다. 녹음 파일과 따로 두며, 없어져도 녹음에서 다시 만들 수 있다.
 */
class VoiceInk(private val data: ByteArray, val size: Int = data.size / 3) {
    val seconds: Double get() = size * STEP

    /** 0(조용함)~1. */
    fun loud(i: Int): Float = at(i, 0) / 255f

    /** 0~1. 높낮이를 알 수 없는 소리(숨, 마찰음)면 음수. */
    fun pitch(i: Int): Float = at(i, 1).let { if (it == 0) -1f else (it - 1) / 254f }

    /** 0(어두운 소리)~1(밝은 소리). */
    fun tone(i: Int): Float = at(i, 2) / 255f

    private fun at(i: Int, k: Int) = if (i in 0 until size) data[i * 3 + k].toInt() and 255 else 0

    fun writeTo(out: java.io.OutputStream) = out.write(data, 0, size * 3)

    fun indexAt(sec: Double): Int = (sec / STEP).toInt().coerceIn(0, (size - 1).coerceAtLeast(0))

    /** 긴 설교를 [n]칸으로 줄인다. 말하지 않은 틈은 세기가 작게 남아 붓이 떨어진다. */
    fun shrink(n: Int): VoiceInk {
        if (size <= n || n <= 0) return this
        val out = ByteArray(n * 3)
        for (k in 0 until n) {
            val a = (k.toLong() * size / n).toInt(); val b = ((k + 1L) * size / n).toInt().coerceAtLeast(a + 1)
            var loud = 0f; var pitch = 0f; var weight = 0f; var tone = 0f
            for (i in a until b) {
                val l = loud(i); loud += l; tone += tone(i)
                val p = pitch(i); if (p >= 0) { pitch += p * l; weight += l }
            }
            val m = b - a
            put(out, k, loud / m, if (weight > 0) pitch / weight else -1f, tone / m)
        }
        // 한 칸에 여러 초를 뭉치면 세기가 고만고만해진다. 그 설교 안에서 센 데와 여린 데가 다시 갈리게 편다.
        if (size / n >= 20) {
            val sorted = (0 until n).map { out[it * 3].toInt() and 255 }.sorted()
            val low = sorted[n / 20]; val high = sorted[n - 1 - n / 20]
            if (high - low >= 6) for (k in 0 until n) { val l = (((out[k * 3].toInt() and 255) - low).toFloat() / (high - low)).coerceIn(0f, 1f); out[k * 3] = ((0.02f + 0.98f * l) * 255).roundToInt().toByte() }
        }
        return VoiceInk(out)
    }

    companion object {
        const val STEP = 0.05
        private const val DIR = "ink"

        fun file(filesDir: File, jobId: String) = File(File(filesDir, DIR), "$jobId.ink")

        fun read(file: File): VoiceInk? = try {
            if (file.isFile && file.length() >= 3) VoiceInk(file.readBytes()) else null
        } catch (_: IOException) { null }

        internal fun put(out: ByteArray, i: Int, loud: Float, pitch: Float, tone: Float) {
            out[i * 3] = (loud.coerceIn(0f, 1f) * 255).roundToInt().toByte()
            out[i * 3 + 1] = (if (pitch < 0) 0 else 1 + (pitch.coerceIn(0f, 1f) * 254).roundToInt()).toByte()
            out[i * 3 + 2] = (tone.coerceIn(0f, 1f) * 255).roundToInt().toByte()
        }
    }
}

/**
 * 소리에서 [VoiceInk]를 뽑는다. 마이크가 멀어도 붓줄이 살도록 그 자리의 조용한 정도와 큰 소리를 스스로 맞춘다.
 * 한 스레드에서만 [feed]를 부른다. [snapshot]과 가장 새 값은 어디서나 읽어도 된다.
 */
class VoiceInkMaker(private val rate: Int, private val onStep: (ByteArray) -> Unit = {}) {
    private val thin = (rate / 8000).coerceAtLeast(1)
    private val low = rate / thin
    private val frame = (low * VoiceInk.STEP).roundToInt()
    private val window = FloatArray(frame)
    private var filled = 0
    private var held = 0f
    private var heldCount = 0
    private var floor = -58f
    private var peak = -26f
    private var pitch = -1f
    private var tone = 0.4f

    @Volatile private var data = ByteArray(3 * 1200)
    @Volatile var size = 0; private set
    @Volatile var loudNow = 0f; private set
    @Volatile var toneNow = 0.4f; private set
    @Volatile var pitchNow = -1f; private set

    fun feed(samples: ShortArray, count: Int) { for (i in 0 until count) push(samples[i] / 32768f) }
    fun feed(samples: FloatArray) { for (s in samples) push(s) }

    private fun push(s: Float) {
        held += s
        if (++heldCount < thin) return
        window[filled++] = held / thin; held = 0f; heldCount = 0
        if (filled == frame) { step(); filled = 0 }
    }

    private fun step() {
        var sum = 0f; var rough = 0f; var mean = 0f
        for (x in window) mean += x
        mean /= frame
        var before = window[0] - mean
        for (x in window) { val y = x - mean; sum += y * y; rough += (y - before) * (y - before); before = y }
        val db = 10 * log10(sum / frame + 1e-9f)
        // 바닥은 천천히 올라가고 바로 내려온다. 꼭대기는 바로 올라가고 천천히 내려온다.
        floor = if (db < floor) floor + (db - floor) * 0.3f else floor + 0.02f
        peak = if (db > peak) peak + (db - peak) * 0.4f else peak - 0.03f
        floor = floor.coerceIn(-72f, -30f); peak = peak.coerceIn(floor + 16f, 0f)
        val loud = ((db - floor - 5f) / (peak - floor - 5f)).coerceIn(0f, 1f)

        val found = if (loud > 0.12f) voicePitch(mean, sum) else -1f
        pitch = when { found < 0 -> -1f; pitch < 0 -> found; else -> pitch + (found - pitch) * 0.55f }
        if (loud > 0.12f) tone += ((sqrt(rough / (sum + 1e-9f)) * 0.9f).coerceIn(0f, 1f) - tone) * 0.35f

        val one = ByteArray(3); VoiceInk.put(one, 0, loud, pitch, tone)
        if ((size + 1) * 3 > data.size) data = data.copyOf(data.size * 2)
        System.arraycopy(one, 0, data, size * 3, 3)
        size++
        loudNow = loud; toneNow = tone; pitchNow = pitch
        onStep(one)
    }

    /** 스스로와 가장 닮은 간격을 찾아 75~380Hz를 0~1로 옮긴다. */
    private fun voicePitch(mean: Float, energy: Float): Float {
        val from = low / 380; val to = minOf(low / 75, frame - 40)
        val like = FloatArray(to + 1); var best = 0f
        for (lag in from..to) {
            var r = 0f
            for (i in 0 until frame - lag) r += (window[i] - mean) * (window[i + lag] - mean)
            like[lag] = r * frame / (frame - lag)
            if (like[lag] > best) best = like[lag]
        }
        if (best < energy * 0.42f) return -1f
        // 두 배, 세 배 간격도 똑같이 닮으므로 충분히 닮은 첫 봉우리를 고른다.
        val at = (from..to).first { like[it] >= best * 0.86f && (it == to || like[it] >= like[it + 1]) && (it == from || like[it] >= like[it - 1]) }
        return (ln(low.toFloat() / at / 75f) / ln(380f / 75f)).coerceIn(0f, 1f)
    }

    fun snapshot(): VoiceInk { val n = size; return VoiceInk(data, n) }
    fun copy(): VoiceInk { val n = size; return VoiceInk(data.copyOf(n * 3)) }
}
