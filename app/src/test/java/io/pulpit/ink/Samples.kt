package io.pulpit.ink

import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.data.voice.VoiceInkMaker
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** 화면 시험과 스토어 그림에 쓰는 지어낸 설교. 실제 사람의 녹음이 아니다. */
object Samples {
    /** 말소리를 흉내 낸 음을 앱과 같은 길로 붓줄로 바꾼다. */
    fun voice(seconds: Int, seed: Int = 3): VoiceInkMaker {
        val rate = 8000; val random = Random(seed); val maker = VoiceInkMaker(rate)
        val buffer = FloatArray(rate / 20)
        var phase = 0.0; var left = 0; var amp = 0.0; var want = 0.0; var pitch = 140.0; var to = 140.0; var rest = 0; var bright = 0.3
        repeat(seconds * 20) {
            for (i in buffer.indices) {
                if (rest > 0) { rest--; want = 0.0 } else if (--left <= 0) {
                    left = (rate * (0.12 + random.nextDouble() * 0.18)).toInt()
                    if (random.nextDouble() < 0.09) { rest = (rate * (0.35 + random.nextDouble() * 0.8)).toInt() }
                    want = 0.08 + random.nextDouble() * 0.32; to = 105 + random.nextDouble() * 120; bright = 0.1 + random.nextDouble() * 0.7
                }
                amp += (want - amp) * 0.004; pitch += (to - pitch) * 0.0015
                phase += 2 * PI * pitch / rate
                buffer[i] = (amp * (sin(phase) + bright * sin(phase * 3) + 0.4 * bright * sin(phase * 7)) + (random.nextDouble() - 0.5) * 0.002).toFloat()
            }
            maker.feed(buffer)
        }
        return maker
    }

    fun ink(seconds: Int, seed: Int = 3): VoiceInk = voice(seconds, seed).copy()

    /** [job]의 길이만큼 이어지는 붓줄. 짧은 소리를 늘여 만든다. */
    val whole: VoiceInk by lazy { val some = ink(105, 9); val bytes = java.io.ByteArrayOutputStream().also(some::writeTo).toByteArray(); VoiceInk(ByteArray((job.durationSec * 20).toInt() * 3) { val i = it / 3 * some.size / (job.durationSec * 20).toInt(); bytes[i * 3 + it % 3] }) }

    fun day(month: Int, day: Int): Long = Calendar.getInstance(TimeZone.getDefault()).run { clear(); set(2026, month - 1, day, 11, 0); timeInMillis }

    private val lines = listOf(
        0.0 to "오늘 우리가 읽은 말씀은 누가복음 15:11 로 시작하는 이야기입니다.",
        5.2 to "한 아버지에게 두 아들이 있었습니다.",
        8.4 to "작은아들은 자기 몫을 받아 먼 나라로 떠났고, 거기서 가진 것을 다 써 버렸습니다.",
        16.0 to "흉년이 들었을 때 그는 돼지를 치는 집에 붙어살았습니다.",
        22.8 to "그제야 그는 아버지 집을 떠올립니다.",
        26.1 to "여기서 우리는 그가 무엇을 깨달았는지 눈여겨보아야 합니다.",
        31.9 to "그는 용서받을 자격을 떠올린 것이 아니라, 돌아갈 집이 있다는 사실을 떠올렸습니다.",
        41.5 to "아직도 거리가 먼데 아버지가 그를 보고 달려갑니다.",
        46.0 to "로마서 5:8 말씀처럼, 우리가 아직 죄인이었을 때에 그 사랑이 먼저 왔습니다.",
        54.3 to "아들이 준비한 말을 다 하기도 전에 아버지는 옷을 가져오라고 합니다.",
        61.0 to "잔치가 시작되었습니다.",
        64.8 to "그런데 밭에서 돌아온 큰아들은 집에 들어가려 하지 않습니다.",
        71.2 to "그는 늘 아버지 곁에 있었지만, 아버지의 마음과는 멀리 있었습니다.",
    )

    fun segments(jobId: String) = lines.mapIndexed { i, (at, text) -> SermonSegment(i + 1, jobId, at, lines.getOrNull(i + 1)?.first?.minus(0.4) ?: 78.0, text, "설교자") }

    val job = SermonJob(
        "a", "먼저 달려온 아버지", "/data/a.m4a", 2538.0, "Done", createdAt = day(12, 27), bibleRefs = "누가복음 15:11, 로마서 5:8", keywords = "아버지, 아들, 집",
        summary = "한 아버지에게 두 아들이 있었습니다. 아직도 거리가 먼데 아버지가 그를 보고 달려갑니다. 그는 늘 아버지 곁에 있었지만, 아버지의 마음과는 멀리 있었습니다.",
        outline = "# 먼저 달려온 아버지\n\n> **오늘의 성경 본문**\n> - 누가복음 15:11\n> - 로마서 5:8\n\n## 1. 설교 도입 (Introduction)\n- **메시지 화두**: 한 아버지에게 두 아들이 있었습니다.\n\n## 2. 설교 본론 (Sermon Body)\n- **대지 1**: 그는 돌아갈 집이 있다는 사실을 떠올렸습니다.\n  - *이어지는 내용*: 아직도 거리가 먼데 아버지가 그를 보고 달려갑니다.\n- **대지 2**: 아들이 준비한 말을 다 하기도 전에 아버지는 옷을 가져오라고 합니다.\n\n## 3. 결론 및 적용 (Conclusion & Application)\n- **결어 및 교훈**: 그는 늘 아버지 곁에 있었지만, 아버지의 마음과는 멀리 있었습니다.\n",
    )

    val shelf = listOf(
        job,
        SermonJob("b", "기다리는 사람의 겨울", "/data/b.m4a", 2284.0, "Transcribing", createdAt = day(12, 24)),
        SermonJob("c", "광야에 난 길", "/data/c.m4a", 2712.0, "Done", createdAt = day(12, 20), bibleRefs = "이사야 43:19"),
        SermonJob("d", "빈 그물을 씻던 아침", "/data/d.m4a", 2431.0, "Done", createdAt = day(12, 13), bibleRefs = "누가복음 5:5"),
        SermonJob("e", "포도원 품꾼의 하루", "/data/e.m4a", 2120.0, "Done", createdAt = day(11, 29), bibleRefs = "마태복음 20:15"),
        SermonJob("f", "마른 뼈에게 하신 말씀", "/data/f.m4a", 2655.0, "Done", createdAt = day(11, 22), bibleRefs = "에스겔 37:5"),
    )
}
