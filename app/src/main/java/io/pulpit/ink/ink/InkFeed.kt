package io.pulpit.ink.ink

import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.data.voice.VoiceInkMaker
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** 잉크가 무엇을 따라 떨어지는지. */
enum class InkMode {
    /** 드문드문 한 방울씩. 아무 소리도 없을 때의 물. */
    DRIP,
    /** 지금 마이크에 들어오는 목소리. */
    VOICE,
    /** 듣고 있는 녹음의 목소리. */
    TRACK,
    /** 새 문장이 적힐 때마다 한 방울. */
    WRITE,
}

/**
 * 화면이 잉크에 바라는 것. 화면(메인 스레드)이 적고 그리는 스레드가 읽는다.
 * 자리는 모두 화면에서 0~1이고 y는 위에서부터 잰다.
 */
class InkScene {
    @Volatile var mode = InkMode.DRIP
    @Volatile var maker: VoiceInkMaker? = null
    @Volatile var track: VoiceInk? = null
    @Volatile var trackSec: () -> Double = { 0.0 }
    /** 붓끝. 음수면 붓이 없다. */
    @Volatile var penX = -1f
    @Volatile var penY = 0.7f
    /** 글을 읽기 좋게 가리는 정도(0~1). */
    @Volatile var veil = 0f
    /** 아무도 만지지 않는 동안의 밝기(0~1). */
    @Volatile var dim = 1f
    @Volatile var fps = 30
    private val drops = AtomicInteger()

    /** 한 방울 떨어뜨린다. */
    fun drop() { drops.incrementAndGet() }
    internal fun takeDrop(): Boolean { val n = drops.get(); return n > 0 && drops.compareAndSet(n, n - 1) }
}

/** 목소리를 떨어지는 세 방울로 바꾼다. `tools/ink/preview.js`의 inkState와 같은 셈이다. */
internal class InkFeed(private val scene: InkScene) {
    /** 방울마다 x, y, 크기, 세기. */
    val drop = FloatArray(12)
    /** 방울마다 세 안료의 짙기. */
    val tint = FloatArray(9)
    val pen = FloatArray(4)
    var voice = 0f; private set
    var floor = 0.30f; private set

    private var time = 0f
    private var hue = 0.4f
    private var lane = 0f
    private var wait = 0.4f
    private var pulse = 9f
    private var strength = 0f
    private var quiet = true
    private var penForce = 0f
    private val random = Random(7)

    fun step(dt: Float, aspect: Float) {
        time += dt
        val goal = when (scene.mode) {
            InkMode.VOICE -> scene.maker?.let { listen(it.loudNow, it.pitchNow, it.toneNow) } ?: 0f
            InkMode.TRACK -> scene.track?.let { ink -> val i = ink.indexAt(scene.trackSec()); listen(ink.loud(i), ink.pitch(i), ink.tone(i)) } ?: 0f
            InkMode.DRIP -> { wait -= dt; if (wait <= 0) { splash(0.62f + random.nextFloat() * 0.2f); wait = 2.6f + random.nextFloat() * 2.2f }; beat(dt) }
            InkMode.WRITE -> {
                // 첫 문장이 나오기까지 한참 걸리는 동안에도 물이 멎지 않게 이따금 여린 방울을 떨어뜨린다.
                wait -= dt
                if (pulse > 0.25f && scene.takeDrop()) { splash(0.9f); wait = 5f } else if (wait <= 0) { splash(0.5f); wait = 3.4f + random.nextFloat() * 2f }
                beat(dt)
            }
        }
        voice += (goal - voice) * (1 - exp(-dt * if (goal > voice) 24f else 7.5f))

        val v = voice
        val x = 0.5f + 0.055f * sin(time * 0.37f) + 0.03f * sin(time * 0.91f)
        val gap = GAP + 0.02f * v
        val p = v.pow(1.4f)
        val mix = floatArrayOf(0.55f + 0.45f * (1 - hue), 0.35f + 0.65f * (1 - abs(hue - 0.5f) * 2), 0.25f + 0.75f * hue)
        tint.fill(0f)
        for (i in 0..2) {
            drop[i * 4] = x + (i - 1) * gap / aspect * 0.5f + lane * 0.03f
            drop[i * 4 + 1] = TOP
            drop[i * 4 + 2] = SIZE * (0.8f + 0.7f * v)
            drop[i * 4 + 3] = FORCE * p * (0.7f + 0.5f * mix[i])
            tint[i * 4] = TINT * p * mix[i]
        }
        // 붓끝은 움직임이 튀지 않게 뒤따른다. 줄이 바뀌면 바로 새 줄 머리로 간다.
        val on = scene.penX >= 0
        penForce += ((if (on) PEN else 0f) - penForce) * (1 - exp(-dt * 3f))
        val y = (1 - scene.penY) * CROP
        if (on) pen[0] = if (abs(scene.penX - pen[0]) > 0.2f) scene.penX else pen[0] + (scene.penX - pen[0]) * (1 - exp(-dt * 12f))
        pen[1] = y; pen[2] = 0.16f; pen[3] = if (penForce < 0.01f) 0f else penForce
        floor = if (on) y + 0.06f else 0.16f
    }

    private fun listen(loud: Float, pitch: Float, tone: Float): Float {
        if (loud > 0.1f) {
            // 낮고 어두운 소리는 청금석, 가운데는 주홍, 높고 밝은 소리는 금.
            val to = if (pitch >= 0) pitch * 0.65f + tone * 0.35f else tone
            hue += (((to - 0.42f) * 1.9f + 0.5f).coerceIn(0f, 1f) - hue) * 0.16f
            if (quiet) { quiet = false; lane = random.nextFloat() - 0.5f }
        } else quiet = true
        return loud.pow(0.85f)
    }

    private fun splash(size: Float) { pulse = 0f; strength = size; hue = HUES[random.nextInt(HUES.size)]; lane = (random.nextFloat() - 0.5f) * 2 }

    private fun beat(dt: Float): Float { pulse += dt; return if (pulse < 0.26f) strength else 0f }

    companion object {
        const val CROP = 0.92f
        private const val TOP = 0.95f
        private const val SIZE = 0.035f
        private const val GAP = 0.12f
        private const val FORCE = 0.5f
        private const val TINT = 16f
        private const val PEN = 1.5f
        private val HUES = floatArrayOf(0.05f, 0.5f, 0.92f, 0.25f, 0.7f)
    }
}
