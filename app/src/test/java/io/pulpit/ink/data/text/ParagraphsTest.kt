package io.pulpit.ink.data.text

import io.pulpit.ink.data.model.SermonSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParagraphsTest {
    private fun line(at: Double, end: Double, text: String) = SermonSegment(jobId = "a", startSec = at, endSec = end, text = text)

    @Test
    fun breaksWhereTheSpeakerRested() {
        val long = "한 아버지에게 두 아들이 있었습니다. ".repeat(4)
        val parts = Paragraphs.of(listOf(line(0.0, 5.0, long), line(5.2, 9.0, long), line(11.0, 15.0, long)))
        assertEquals(listOf(2, 1), parts.map { it.size })
    }

    @Test
    fun shortPhrasesStayTogetherEvenWithRests() {
        assertEquals(1, Paragraphs.of(List(3) { line(it * 5.0, it * 5.0 + 1, "아멘.") }).size)
    }

    @Test
    fun nothingIsLostOrReordered() {
        val all = List(400) { line(it * 3.0, it * 3.0 + if (it % 7 == 0) 1.0 else 2.9, "문장 $it 입니다") }
        val parts = Paragraphs.of(all)
        assertEquals(all, parts.flatten())
        assertTrue(parts.all { p -> p.sumOf { it.text.length } < 620 })
    }

    @Test
    fun longSermonOutlineStaysShort() {
        val all = List(600) { line(it * 4.0, it * 4.0 + 3, "이것은 $it 번째 문장입니다.") }
        val outline = OfflineTextProcessor.generateSermonOutline("긴 설교", Paragraphs.text(all), "")
        val points = outline.lines().count { it.startsWith("- **대지") || it.startsWith("- **Point") }
        assertTrue("대지 $points 개", points in 3..8)
    }
}
