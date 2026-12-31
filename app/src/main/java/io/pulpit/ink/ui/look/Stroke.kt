package io.pulpit.ink.ui.look

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import io.pulpit.ink.data.voice.VoiceInk
import kotlin.math.abs
import kotlin.math.pow

/**
 * 목소리로 그은 붓줄 하나. 세로 자리는 높낮이, 굵기는 세기, 끊긴 데는 쉼이다.
 * 한 줄은 [count]칸이고 [from]부터 있는 만큼만 긋는다.
 */
class Stroke(ink: VoiceInk, from: Int, private val count: Int, private val rect: Rect, thick: Float, bend: Float = 1f) {
    val path = Path()
    private val halo = Path()
    private val bleed = Path()
    private val stops: Array<Pair<Float, Color>>
    /** 붓끝의 자리. */
    val tip: Offset

    init {
        val n = (ink.size - from).coerceIn(0, count)
        val y = FloatArray(n); val w = FloatArray(n)
        var mean = 0f; var known = 0
        for (i in 0 until n) { val p = ink.pitch(from + i); if (p >= 0) { mean += p; known++ } }
        mean = if (known > 0) mean / known else 0.4f
        var spread = 0f
        for (i in 0 until n) { val p = ink.pitch(from + i); if (p >= 0) spread += abs(p - mean) }
        // 말투가 단조로워도, 긴 설교를 줄여 그려도 오르내림이 보이게 그 줄의 폭에 맞춘다.
        val gain = (0.19f * known / (spread + 1e-3f)).coerceIn(1.3f, 7f)
        // 높낮이는 이 줄의 가운데를 기준으로 펼친다. 모르는 자리는 앞 높이를 잇는다.
        var level = 0f
        for (i in 0 until n) {
            val p = ink.pitch(from + i)
            val to = if (p >= 0) ((p - mean) * gain).coerceIn(-0.5f, 0.5f) else level * 0.92f
            level += (to - level) * 0.22f
            y[i] = rect.center.y - level * rect.height * 0.62f * bend
        }
        for (i in 0 until n) {
            val l = (ink.loud(from + i - 1) + 2 * ink.loud(from + i) + ink.loud(from + i + 1)) / 4
            w[i] = if (l < 0.05f) 0f else thick * (0.08f + 0.92f * l.pow(1.35f))
        }
        // 붓은 관성이 있어 떨지 않는다. 끊긴 자리는 끊긴 채로 둔다.
        repeat(3) { soften(y) { true }; soften(w) { w[it] > 0f } }
        val step = rect.width / count
        fun x(i: Int) = rect.left + (i + 0.5f) * step
        var a = 0
        while (a < n) {
            if (w[a] <= 0f) { a++; continue }
            var b = a
            while (b < n && w[b] > 0f) b++
            brush(path, a, b, y, w, 0.5f, step, ::x); brush(halo, a, b, y, w, 0.95f, step, ::x); brush(bleed, a, b, y, w, 1.6f, step, ::x)
            a = b
        }
        tip = Offset(rect.left + n * step, if (n > 0) y[n - 1] else rect.center.y)

        val cells = 14
        val hues = FloatArray(cells) { k ->
            var hue = 0f; var weight = 1e-3f
            for (i in n * k / cells until n * (k + 1) / cells) { val l = ink.loud(from + i); val p = ink.pitch(from + i); hue += l * (if (p >= 0) p * 0.65f + ink.tone(from + i) * 0.35f else ink.tone(from + i)); weight += l }
            hue / weight
        }
        val middle = hues.average().toFloat(); val wide = hues.map { abs(it - middle) }.average().toFloat()
        // 낮고 높은 대목이 한 줄 안에서 청금석과 금으로 갈린다.
        stops = Array(cells) { k -> ((k + 0.5f) / cells) to pigment(((hues[k] - middle) * (0.27f / (wide + 1e-3f)).coerceIn(1.6f, 9f) + 0.5f).coerceIn(0f, 1f)) }
    }

    private inline fun soften(v: FloatArray, live: (Int) -> Boolean) {
        if (v.size < 3) return
        var before = v[0]
        for (i in 1 until v.size - 1) { val now = v[i]; if (live(i) && live(i - 1) && live(i + 1)) v[i] = (before + 2 * now + v[i + 1]) / 4; before = now }
    }

    private fun brush(into: Path, a: Int, b: Int, y: FloatArray, w: FloatArray, half: Float, step: Float, x: (Int) -> Float) {
        // 붓을 댄 자리와 뗀 자리는 뾰족하게.
        into.moveTo(x(a) - step * 0.6f, y[a])
        var px = x(a) - step * 0.6f; var py = y[a]
        for (i in a until b) { val nx = x(i); val ny = y[i] - w[i] * half; into.quadraticTo(px, py, (px + nx) / 2, (py + ny) / 2); px = nx; py = ny }
        into.quadraticTo(px, py, x(b - 1) + step * 0.6f, y[b - 1])
        px = x(b - 1) + step * 0.6f; py = y[b - 1]
        for (i in b - 1 downTo a) { val nx = x(i); val ny = y[i] + w[i] * half * 0.86f; into.quadraticTo(px, py, (px + nx) / 2, (py + ny) / 2); px = nx; py = ny }
        into.close()
    }

    private fun tint(width: Float) = Brush.horizontalGradient(colorStops = stops, startX = rect.left, endX = rect.left + width)

    fun draw(on: DrawScope, alpha: Float = 1f) = with(on) {
        val brush = tint((tip.x - rect.left).coerceAtLeast(1f))
        drawPath(bleed, brush, alpha * 0.045f)
        drawPath(halo, brush, alpha * 0.10f)
        drawPath(path, brush, alpha)
    }

    /** [part](0~1)까지는 [done]의 짙기로, 그 뒤는 [rest]의 짙기로 긋는다. */
    fun draw(on: DrawScope, part: Float, done: Float, rest: Float) = with(on) {
        val x = rect.left + rect.width * part.coerceIn(0f, 1f)
        clipRect(right = x) { draw(this, done) }
        clipRect(left = x) { draw(this, rest) }
    }

    companion object {
        /** 낮은 목소리는 청금석, 가운데는 상아, 높은 목소리는 금. 주홍은 성경 구절과 도장에만 쓴다. */
        fun pigment(hue: Float): Color = if (hue < 0.5f) lerp(Color(0xFF7FA2F6), Color(0xFFF0E4CE), hue * 2) else lerp(Color(0xFFF0E4CE), Color(0xFFF0B65A), hue * 2 - 1)
    }
}
