package io.pulpit.ink.data.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SermonShareTextTest {

    private fun build(summary: String?, outline: String?, paragraphs: List<String>) =
        SermonShareText.build(
            title = "주일 설교",
            summary = summary,
            outline = outline,
            transcriptParagraphs = paragraphs,
            summaryHeading = "요약",
            outlineHeading = "개요",
            transcriptHeading = "전사문"
        )

    @Test
    fun includesSummaryOutlineAndTranscript() {
        val text = build("요약 내용", "# 주일 설교\n\n## 1. 설교 도입", listOf("첫 문단.", "둘째 문단."))

        assertEquals(
            "주일 설교\n\n[요약]\n요약 내용\n\n[개요]\n# 주일 설교\n\n## 1. 설교 도입\n\n[전사문]\n첫 문단.\n\n둘째 문단.",
            text
        )
    }

    @Test
    fun untranscribedSermonSharesOnlyItsTitle() {
        val text = build(summary = null, outline = null, paragraphs = emptyList())

        assertEquals("주일 설교", text)
        assertFalse(text.contains("null"))
    }

    @Test
    fun blankPartsAreLeftOut() {
        val text = build(summary = "  ", outline = "개요 내용", paragraphs = listOf("", "  "))

        assertEquals("주일 설교\n\n[개요]\n개요 내용", text)
    }
}
