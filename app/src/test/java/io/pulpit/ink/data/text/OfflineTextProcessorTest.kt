package io.pulpit.ink.data.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Rigorous JUnit validation test suite verifying natural language processing,
 * spacing/spelling grammar corrections, canonical Bible verse parsers,
 * and outline/summary generations on OfflineTextProcessor.
 */
class OfflineTextProcessorTest {
    // The processor picks Korean vs English output from the default locale, and these
    // tests assert the Korean output. Pin it so they don't depend on the host locale
    // (they passed on a ko-KR dev machine but failed on an en-US CI runner).
    private lateinit var savedLocale: Locale

    @Before
    fun pinKoreanLocale() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.KOREA)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(savedLocale)
    }

    @Test
    fun testKoreanGrammarAndSpacingCorrection() {
        // 1. Spacing check for auxiliary verb '수 있다'
        val spaceInput1 = "우리는 말씀대로 행할수있다 믿음이 충만해진다."
        val corrected1 = OfflineTextProcessor.correctTranscript(spaceInput1)
        assertTrue("수 있다 띄어쓰기 교정이 누락되었습니다.", corrected1.contains("행할 수 있다"))

        // 2. Spacing check for auxiliary noun '것 이다'
        val spaceInput2 = "이것이 오늘 선포될것같습니다 감사한일입니다."
        val corrected2 = OfflineTextProcessor.correctTranscript(spaceInput2)
        assertTrue("것 같다 띄어쓰기 교정이 누락되었습니다.", corrected2.contains("선포될 것 같습니다"))

        // 3. Spacing check for '때문 에'
        val spaceInput3 = "우리의 죄때문에 십자가를 지셨습니다."
        val corrected3 = OfflineTextProcessor.correctTranscript(spaceInput3)
        assertTrue("때문에 띄어쓰기 교정이 누락되었습니다.", corrected3.contains("죄 때문에"))

        // 4. Negation '안' vs '않' grammar checking
        val negInput1 = "이렇게 살면 안돼고 말씀을 들어야 합니다."
        val correctedNeg1 = OfflineTextProcessor.correctTranscript(negInput1)
        assertTrue("안 되고 맞춤법 교정이 누락되었습니다.", correctedNeg1.contains("안 되고"))

        val negInput2 = "기도하지 안는사람은 낙망합니다."
        val correctedNeg2 = OfflineTextProcessor.correctTranscript(negInput2)
        assertTrue("않는 맞춤법 교정이 누락되었습니다.", correctedNeg2.contains("않는사람은"))

        // 5. Common spelling typo corrections
        val typoInput = "오늘도 승리하시길 바래요 어떻게해서든 살아냅시다."
        val correctedTypo = OfflineTextProcessor.correctTranscript(typoInput)
        assertTrue("바라요 맞춤법 교정이 누락되었습니다.", correctedTypo.contains("바라요"))
        assertTrue("어떻게 해서든 맞춤법 교정이 누락되었습니다.", correctedTypo.contains("어떻게 해서든"))
    }

    @Test
    fun testBiblePassageParsingAndNormalization() {
        val transcriptWithVerses = """
            오늘 설교 본문은 창 1:1입니다. 
            또한 신약성경 요한복음 3장 16절 말씀과 마태복음 28:19-20 구절을 함께 묵상하겠습니다.
            마지막으로 계시록 22:21 말씀으로 마무리합니다.
        """.trimIndent()

        // 1. Extract canonical scripture list
        val extractedRefs = OfflineTextProcessor.extractBibleReferences(transcriptWithVerses)
        
        assertTrue("창세기 표준 구절 추출 실패", extractedRefs.contains("창세기 1:1"))
        assertTrue("요한복음 표준 구절 추출 실패", extractedRefs.contains("요한복음 3:16"))
        assertTrue("마태복음 범위 구절 추출 실패", extractedRefs.contains("마태복음 28:19-20"))
        assertTrue("요한계시록 표준 구절 추출 실패", extractedRefs.contains("요한계시록 22:21"))

        // 2. In-place transcript verse normalization check
        val normalizedTranscript = OfflineTextProcessor.correctTranscript(transcriptWithVerses)
        assertTrue("본문 내 요한복음 3:16 정형화 변환 실패", normalizedTranscript.contains("요한복음 3:16"))
        assertTrue("본문 내 마태복음 28:19-20 정형화 변환 실패", normalizedTranscript.contains("마태복음 28:19-20"))
    }

    @Test
    fun testTheologicalProperNounsAndKeywordsExtraction() {
        val transcript = """
            하나님은 아브라함과 다윗을 통해 구원의 언약을 주셨습니다. 
            예수 그리스도의 십자가 은혜는 복음의 핵심이며, 
            성령의 교통하심을 통해 우리의 믿음과 사랑이 자라나게 됩니다. 
            구원의 기쁨으로 예루살렘 성전에서 드리는 예배는 승리하는 삶의 비결입니다.
        """.trimIndent()

        // 1. Keyword extraction (TF frequency stopword filtered)
        val keywords = OfflineTextProcessor.extractKeywords(transcript)
        
        // Stops words like '은', '는', '통해' should not be present
        assertTrue("불용어가 걸러지지 않았습니다.", !keywords.contains("통해"))
        assertTrue("구원 키워드 추출 실패", keywords.contains("구원의") || keywords.contains("구원"))

        // 2. Proper theological nouns extraction
        val properNouns = OfflineTextProcessor.extractProperNouns(transcript)
        
        assertTrue("예수 추출 실패", properNouns.contains("예수"))
        assertTrue("하나님 추출 실패", properNouns.contains("하나님"))
        assertTrue("아브라함 추출 실패", properNouns.contains("아브라함"))
        assertTrue("다윗 추출 실패", properNouns.contains("다윗"))
        assertTrue("예루살렘 추출 실패", properNouns.contains("예루살렘"))
    }

    @Test
    fun testHomileticOutlineAndSummaryGeneration() {
        val transcript = """
            사랑하는 성도 여러분, 오늘 우리는 소망에 대해 묵상합니다. 
            고통과 두려움 속에 있을 때에도 주님의 은혜를 믿읍시다.
            성경 말씀 요한복음 3장 16절에 나와 있듯이 주님의 사랑은 언제나 우리와 함께 하십니다.
            낙심하지 말고 하루를 말씀 속에서 승리하며 나아갑시다.
            주님의 축복이 여러분에게 충만하길 축원합니다.
        """.trimIndent()

        val title = "소망의 인내와 승리"
        val refs = OfflineTextProcessor.extractBibleReferences(transcript)

        // 1. Summary Generation Check
        val summary = OfflineTextProcessor.generateSummary(title, transcript)
        assertTrue("요약이 올바르게 생성되지 않았습니다.", summary.startsWith("오늘 선포된 설교 「소망의 인내와 승리」에서는"))
        assertTrue("요약에 본문 첫 문장의 핵심 화두가 포함되지 않았습니다.", summary.contains("소망에 대해 묵상합니다"))

        // 2. Outline Generation Check
        val outline = OfflineTextProcessor.generateSermonOutline(title, transcript, refs)
        
        // Verify markdown headings and blockquotes
        assertTrue("마크다운 설교 제목 생성 오류", outline.contains("# 소망의 인내와 승리"))
        assertTrue("성경 인용 영역 오류", outline.contains("> - 요한복음 3:16"))
        assertTrue("도입 섹션 생성 오류", outline.contains("## 1. 설교 도입 (Introduction)"))
        assertTrue("본론 대지 생성 오류", outline.contains("## 2. 설교 본론 (Sermon Body)"))
        assertTrue("결론 및 적용 섹션 생성 오류", outline.contains("## 3. 결론 및 적용 (Conclusion & Application)"))
    }

    // ---- Regression tests: the corrector must never rewrite a correct sentence ----

    private fun assertUntouched(sentence: String) {
        assertEquals(sentence, OfflineTextProcessor.correctTranscript(sentence))
    }

    @Test
    fun negationRuleLeavesNounsEndingInJiAlone() {
        // "<...지> 안<...>" used to become "<...지> 않<...>" for every word ending in 지.
        assertUntouched("하나님 아버지 안에서 우리는 하나입니다.")
        assertUntouched("아버지 안으로 들어갑니다.")
        assertUntouched("할아버지 안녕하세요.")
        assertUntouched("지금까지 안전하게 지켜 주셨습니다.")
        assertUntouched("이 메시지 안에 담긴 뜻을 봅시다.")
        assertUntouched("편지 안을 들여다보면 사랑이 있습니다.")
        assertUntouched("아이가 강아지 안고 왔습니다.")
        assertUntouched("그리스도 예수 안에서 자유합니다.")
    }

    @Test
    fun negationRuleStillFixesVerbEndings() {
        assertEquals("말씀대로 하지 않았습니다.", OfflineTextProcessor.correctTranscript("말씀대로 하지 안았습니다."))
        assertEquals("뜻대로 되지 않으면 원망합니다.", OfflineTextProcessor.correctTranscript("뜻대로 되지 안으면 원망합니다."))
        assertEquals("그러면 안 되는 것입니다.", OfflineTextProcessor.correctTranscript("그러면 않되는 것입니다."))
    }

    @Test
    fun spacingRulesNeverJoinSeparateWords() {
        assertUntouched("받은 것 이상으로 주십니다.")
        assertUntouched("좋은 것 은혜입니다.")
        assertUntouched("믿는 것 이외에는 길이 없습니다.")
        assertUntouched("그 때문 에베소 교회는 달랐습니다.")
        assertEquals("우리가 하는 것은 예배입니다.", OfflineTextProcessor.correctTranscript("우리가 하는것은 예배입니다."))
    }

    @Test
    fun punctuationRuleLeavesEllipsisQuotesAndNumbersAlone() {
        assertUntouched("그렇습니다... 정말 그렇습니다.")
        assertUntouched("주님께서 \"내가 간다.\" 하셨습니다.")
        assertUntouched("모임은 a.m. 9시입니다. 3.16 운동.")
        assertEquals("주님, 감사합니다.", OfflineTextProcessor.correctTranscript("주님,감사합니다."))
    }

    @Test
    fun realWordsAreNotReplaced() {
        assertUntouched("구절판을 나누어 먹었습니다.")
    }

    @Test
    fun spokenReferenceIsNormalizedWithoutLeftoverJeol() {
        assertEquals("요한복음 3:16 말씀입니다.", OfflineTextProcessor.correctTranscript("요한복음 3장 16절 말씀입니다."))
        assertEquals("요한복음 3:16-18을 봅니다.", OfflineTextProcessor.correctTranscript("요한복음 3장 16절-18절을 봅니다."))
        // "절" is only consumed when attached to the verse number.
        assertUntouched("요한복음 3:16 절대 잊지 마십시오.")
    }

    @Test
    fun misheardGospelNamesBecomeReferences() {
        val fixed = OfflineTextProcessor.correctTranscript("오늘 말씀은 누가 보금 15장 11절로 시작합니다. 요한 복음 3장 16절도 봅니다.")
        assertEquals("누가복음 15:11, 요한복음 3:16", OfflineTextProcessor.extractBibleReferences(fixed))
        assertUntouched("누가 복음을 전하겠습니까.")
    }

    @Test
    fun clockTimesAndOrdinaryWordsAreNotBibleReferences() {
        assertUntouched("주일 오전 10:30에 모입니다.")
        assertEquals("", OfflineTextProcessor.extractBibleReferences("주일 오전 10:30에 모입니다."))

        assertUntouched("우리가 나아가 2:1로 이겼습니다.")
        assertEquals("", OfflineTextProcessor.extractBibleReferences("우리가 나아가 2:1로 이겼습니다."))

        assertEquals("", OfflineTextProcessor.extractBibleReferences("하나 1:1 비율입니다."))
    }

    @Test
    fun abbreviationsAreListedButNotRewrittenInTheTranscript() {
        assertUntouched("오늘 본문은 창 1:1입니다.")
        assertEquals("창세기 1:1", OfflineTextProcessor.extractBibleReferences("오늘 본문은 창 1:1입니다."))
    }

    @Test
    fun longerBookNamesWinOverTheirPrefixes() {
        assertEquals("예레미야애가 3:22", OfflineTextProcessor.extractBibleReferences("예레미야애가 3장 22절입니다."))
        assertEquals("예레미야애가 3:22입니다.", OfflineTextProcessor.correctTranscript("예레미야애가 3장 22절입니다."))
        assertEquals("요한일서 1:9", OfflineTextProcessor.extractBibleReferences("요일 1:9 말씀"))
        assertEquals("고린도전서 13:13", OfflineTextProcessor.extractBibleReferences("고전 13:13 말씀"))
    }

    @Test
    fun outlineContainsOnlyTextFromTheSermon() {
        val transcript = "오늘은 감사에 대해 나눕니다. 감사는 선택입니다.\n\n범사에 감사하라는 말씀을 기억합시다. 감사는 훈련입니다."
        val outline = OfflineTextProcessor.generateSermonOutline("감사", transcript, "")

        // Stock sentences the generator used to add to every outline.
        assertTrue(!outline.contains("영적 본질"))
        assertTrue(!outline.contains("실천 과제"))
        assertTrue(!outline.contains("하루 3번 기도하기"))
        assertTrue(!outline.contains("믿음의 전진"))
        assertTrue(!outline.contains("마음에 새기고 묵상합니다"))

        // Every bullet's content is a piece of the transcript.
        val flat = transcript.replace("\n\n", " ")
        outline.lines().filter { it.trimStart().startsWith("- ") }.forEach { line ->
            val content = line.substringAfter(": ").removeSuffix("…").trim()
            assertTrue("개요에 설교 밖 문장이 있습니다: $line", flat.contains(content))
        }
    }

    @Test
    fun outlineHeadingsFollowTheLocale() {
        Locale.setDefault(Locale.US)
        val outline = OfflineTextProcessor.generateSermonOutline(
            "Hope", "We begin with hope. Hope does not disappoint.\n\nSo we wait. And we pray.", ""
        )
        assertTrue(outline.contains("## 1. Introduction"))
        assertTrue(outline.contains("## 2. Sermon Body"))
        assertTrue(outline.contains("## 3. Conclusion"))
        assertTrue(!outline.contains("설교"))
        assertTrue(!outline.contains("Meditate deeply"))
    }

    @Test
    fun unpunctuatedTranscriptIsNotReturnedWholeAsItsSummary() {
        val longRun = (1..200).joinToString(" ") { "말씀을 붙들고 살아갑니다" }
        val summary = OfflineTextProcessor.generateSummary("제목", longRun)
        assertTrue(summary.length <= 401)
        assertTrue(summary.endsWith("…"))
    }
}
