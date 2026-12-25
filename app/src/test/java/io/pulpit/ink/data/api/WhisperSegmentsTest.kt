package io.pulpit.ink.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhisperSegmentsTest {

    @Test
    fun parsesTimesInCentisecondsAndAddsTheChunkOffset() {
        val raw = "0\t350\t 오늘 본문은 요한복음입니다.\n350\t1275\t 함께 읽겠습니다.\n"
        val segments = WhisperSegments.parse(raw.toByteArray(Charsets.UTF_8), offsetSec = 120.0)

        assertEquals(2, segments.size)
        assertEquals(TimedText(120.0, 123.5, "오늘 본문은 요한복음입니다."), segments[0])
        assertEquals(TimedText(123.5, 132.75, "함께 읽겠습니다."), segments[1])
    }

    @Test
    fun skipsEmptySegmentsAndBlankLines() {
        val segments = WhisperSegments.parse("0\t100\t   \n\n100\t200\t아멘\n")
        assertEquals(listOf(TimedText(1.0, 2.0, "아멘")), segments)
    }

    @Test
    fun keepsTabsInsideTheTextAndNeverEndsBeforeItStarts() {
        val segments = WhisperSegments.parse("500\t300\t첫째\t둘째\n")
        assertEquals(listOf(TimedText(5.0, 5.0, "첫째\t둘째")), segments)
    }

    @Test
    fun malformedLineKeepsItsWords() {
        val segments = WhisperSegments.parse("0\t100\t하나\n형식이 다른 줄\n")
        assertEquals(listOf(TimedText(0.0, 1.0, "하나 형식이 다른 줄")), segments)

        val onlyStray = WhisperSegments.parse("형식이 다른 줄", offsetSec = 7.0)
        assertEquals(listOf(TimedText(7.0, 7.0, "형식이 다른 줄")), onlyStray)
    }

    @Test
    fun emptyOutputGivesNoSegments() {
        assertEquals(emptyList<TimedText>(), WhisperSegments.parse(ByteArray(0)))
    }

    @Test
    fun languageSettingMapsToWhisperCode() {
        assertEquals("ko", WhisperOptions.whisperLanguage("ko", deviceLanguage = "en"))
        assertEquals("en", WhisperOptions.whisperLanguage("en", deviceLanguage = "ko"))
        assertEquals("auto", WhisperOptions.whisperLanguage("auto", deviceLanguage = "ko"))
        assertEquals("ko", WhisperOptions.whisperLanguage("device", deviceLanguage = "ko"))
        assertEquals("en", WhisperOptions.whisperLanguage(null, deviceLanguage = "en"))
        assertEquals("auto", WhisperOptions.whisperLanguage("device", deviceLanguage = ""))
    }

    @Test
    fun topicHintBecomesInitialPrompt() {
        assertEquals("은혜, 탕자의 비유", WhisperOptions.initialPrompt("  은혜,\n탕자의   비유 "))
        assertNull(WhisperOptions.initialPrompt(null))
        assertNull(WhisperOptions.initialPrompt("   "))
        assertEquals(200, WhisperOptions.initialPrompt("가".repeat(500))!!.length)
        assertEquals("믿음", WhisperOptions.initialPrompt("믿음\uD83D\uDE4F"))
    }
}
