package io.pulpit.ink.data.text

import android.content.Context
import android.util.Log
import java.util.Locale
import java.util.regex.Pattern

/**
 * High-performance, fully deterministic, on-device Natural Language Processing engine.
 *
 * Implements:
 * 1. Korean Grammar & Space Correction (Rules + Dictionary)
 * 2. High-precision Bible Passage Regex Extraction and Normalization
 * 3. Text-frequency based Stopword-filtered Keyword & Proper Noun Extraction
 * 4. Homiletical structural Outline & Summary compiler
 */
object OfflineTextProcessor {
    private const val TAG = "OfflineTextProcessor"
    private const val MAX_SHORT_SUMMARY_CHARS = 400
    private const val MAX_OUTLINE_POINTS = 8

    // Standard Korean Bible Books mapping: Full Name -> Preferred Abbreviation
    private val bibleBooks = mapOf(
        "창세기" to "창", "출애굽기" to "출", "레위기" to "레", "민수기" to "민", "신명기" to "신",
        "여호수아" to "여", "사사기" to "삿", "룻기" to "룻", "사무엘상" to "삼상", "사무엘하" to "삼하",
        "열왕기상" to "왕상", "열왕기하" to "왕하", "역대상" to "대상", "역대하" to "대하",
        "에스라" to "스", "느헤미야" to "느", "에스더" to "에", "욥기" to "욥", "시편" to "시",
        "잠언" to "잠", "전도서" to "전", "아가" to "아", "이사야" to "사", "예레미야" to "렘",
        "예레미야애가" to "애", "에스겔" to "겔", "다니엘" to "단", "호세아" to "호", "요엘" to "욜",
        "아모스" to "암", "오바디야" to "옵", "요나" to "욘", "미가" to "미", "나훔" to "나",
        "하박국" to "합", "스바냐" to "습", "학개" to "학", "스가랴" to "슥", "말라기" to "말",
        "마태복음" to "마", "마가복음" to "막", "누가복음" to "누", "요한복음" to "요", "사도행전" to "행",
        "로마서" to "롬", "고린도전서" to "고전", "고린도후서" to "고후", "갈라디아서" to "갈",
        "에베소서" to "엡", "빌립보서" to "빌", "골로새서" to "골", "데살로니가전서" to "살전",
        "데살로니가후서" to "살후", "디모데전서" to "딤전", "디모데후서" to "딤후", "디도서" to "딛",
        "빌레몬서" to "몬", "히브리서" to "히", "야고보서" to "약", "베드로전서" to "벧전",
        "베드로후서" to "벧후", "요한일서" to "요일", "요한이서" to "요이", "요한삼서" to "요삼",
        "유다서" to "유", "요한계시록" to "계"
    )

    private val abbToFull = bibleBooks.entries.associate { it.value to it.key }

    // Spoken short forms that are not in the canonical table.
    private val bookAliases = mapOf("계시록" to "요한계시록")

    // Longest name first, so "예레미야애가" is never read as "예레미야" and "요일" never as "요".
    private val fullBookNames = (bibleBooks.keys + bookAliases.keys).sortedByDescending { it.length }
    private val abbreviations = abbToFull.keys.sortedByDescending { it.length }

    // chapter (장|:) verse, an optional attached "절", an optional "-verse" range.
    // "절" is only consumed when glued to the number, so "3:16 절대" keeps its word.
    private const val REFERENCE_TAIL =
        "\\s*(\\d{1,3})\\s*(?:장|:)\\s*(\\d{1,3})(?:절)?(?:\\s*[-~]\\s*(\\d{1,3})(?:절)?)?"

    // A book name must not continue a Korean word: "오전 10:30" is not 전도서 and
    // "나아가 2:1" is not 아가.
    private const val NOT_INSIDE_WORD = "(?<![가-힣])"

    // Used to rewrite the transcript in place. Full names only — one-syllable
    // abbreviations (전, 약, 시, 나 …) are ordinary words too, and a wrong guess here
    // would change what the preacher said.
    private val fullNamePattern = Pattern.compile(
        NOT_INSIDE_WORD + "(" + fullBookNames.joinToString("|") + ")" + REFERENCE_TAIL
    )

    // Used to list references. Abbreviations are accepted here because a wrong guess
    // only adds an entry to the list; the transcript itself is left alone.
    private val anyBookPattern = Pattern.compile(
        NOT_INSIDE_WORD + "(" + (fullBookNames + abbreviations).joinToString("|") + ")" + REFERENCE_TAIL
    )

    // Predefined theological proper nouns for extraction
    private val theologicalNouns = setOf(
        "예수", "그리스도", "하나님", "여호와", "성령", "십자가", "복음", "구원", "은혜", "예배", "예루살렘", "갈릴리", "유대",
        "아브라함", "모세", "다윗", "바울", "베드로", "요셉", "노아", "솔로몬", "천국", "믿음", "소망", "사랑", "기도",
        "사도", "선지자", "제자", "베들레헴", "이스라엘", "가나안", "성전", "율법", "계명", "부활", "영생", "보혈", "임마누엘"
    )

    // Korean spacing/spelling corrections. Every rule here must be safe on text it was
    // not written for: a transcript is a record of what was said, so a rule that can
    // rewrite a correct sentence does more harm than the typo it fixes. Rules only
    // insert a missing space or fix a spelling that is wrong in every context.
    private val correctionRules = listOf(
        // Space correction around auxiliary verbs & adjectives
        Regex("([가-힣]+[을ㄹ할될갈볼올줄알먹을])\\s*(수)\\s*(있다|없다|있고|있으며|없고|없으며|있습니다|없습니다|있죠|없죠)") to "$1 수 $3",
        // '것' + adjective (space needed)
        Regex("([가-힣]+[할ㄹ될갈볼올은는던])\\s*(것)\\s*(같다|같습니다)") to "$1 것 $3",
        // '것' glued to the word before it: 하는것은 -> 하는 것은. An existing space after
        // '것' is never removed — "받은 것 이상으로" and "좋은 것 은혜" are separate words.
        Regex("([가-힣]+[할될갈볼올은는던])것(이다|입니다|이라|은|이|을|으로|에|과|와)") to "$1 것$2",
        // '것 입니다' / '것 이다' at the end of a word: the copula attaches.
        Regex("([가-힣]+[할될갈볼올은는던]\\s*것)\\s+(입니다|이다)(?![가-힣])") to "$1$2",
        // '때문' glued to the word before it: 죄때문에 -> 죄 때문에
        Regex("([가-힣])\\s*때문(에|이다|입니다|이라|의)") to "$1 때문$2",
        // '때문 에' / '때문 입니다' at the end of a word: the particle attaches.
        Regex("때문\\s+(에|입니다|이다)(?![가-힣])") to "때문$1",

        // Negation "안" (부사) vs "않" (보조용언) correction
        Regex("안되고|안돼고") to "안 되고",
        Regex("안된다|안돼다") to "안 된다",
        Regex("안되면|안돼면") to "안 되면",
        Regex("안됬|안돼었|안됫") to "안 됐",
        Regex("않되고|않돼고") to "안 되고",
        Regex("않된다|않돼다") to "안 된다",
        Regex("않되") to "안 되", // 않되는 -> 안 되는
        Regex("안돼") to "안 돼",
        Regex("않하고") to "안 하고",
        // "하지 안는다" -> "하지 않는다". Only after a verb ending (-하지/-되지/-시지) and
        // only before an ending of 않다. "안" after any other word ending in 지 is the
        // noun 안(inside) or another word: 아버지 안에서, 메시지 안에, 지금까지 안전하게.
        Regex("([하되시]지)\\s*안(는|았|습니다|겠|으면|으니|으시|으셨|으며|으려)") to "$1 않$2",

        // Common spelling fixes
        Regex("어떻해") to "어떡해",
        Regex("어떻게해서든|어떡해해서든") to "어떻게 해서든",
        Regex("바래요") to "바라요",
        Regex("하므로써") to "함으로써",
        Regex("되물림") to "대물림",

        // The recogniser often hears a gospel's name as two words or as "보금": 누가 보금 15장 -> 누가복음 15장.
        // Only right before a number, where nothing but a chapter can follow.
        Regex("(마태|마가|누가|요한)\\s*(?:복음|보금)(?=\\s*\\d)") to "$1복음",

        // A missing space after punctuation between two Korean words: 주님,감사 -> 주님, 감사.
        // Limited to Hangul on both sides so "...", closing quotes, "3.16" and "a.m." survive.
        Regex("([가-힣])([.?!,])([가-힣])") to "$1$2 $3"
    )

    // Korean common stopwords for TF keyword extractor
    private val koreanStopwords = setOf(
        "은", "는", "이", "가", "을", "를", "과", "와", "의", "에", "로", "으로", "에서", "하고", "그리고", "하지만", "그러나",
        "그래서", "그", "이", "저", "것", "수", "등", "및", "한", "할", "또", "더", "더욱", "매우", "아주", "오늘", "지금",
        "우리", "저희", "너희", "그들", "때문", "경우", "정도", "통해", "위해", "대한", "대해", "대해서", "가지", "모든",
        "어떤", "어떻게", "이렇게", "그렇게", "저렇게", "이런", "그런", "저런", "많이", "가장", "서로", "스스로", "진짜", "정말",
        "매우", "다시", "바로", "그냥", "단지", "오직", "결국", "먼저", "먼저", "먼저", "먼저", "먼저", "먼저"
    )

    /**
     * Corrects spelling, spacing, and punctuation in a sermon transcript.
     * Fully offline and lightning-fast.
     */
    fun correctTranscript(raw: String): String {
        if (raw.isBlank()) return ""
        var corrected = raw

        // Apply rules-based spacing & spelling correction
        for ((pattern, replacement) in correctionRules) {
            corrected = corrected.replace(pattern, replacement)
        }

        // Normalize spoken references in place ("요한복음 3장 16절" -> "요한복음 3:16").
        // Full book names only; see fullNamePattern.
        val matcher = fullNamePattern.matcher(corrected)
        val sb = StringBuffer()
        while (matcher.find()) {
            matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(formatReference(matcher)))
        }
        matcher.appendTail(sb)
        corrected = sb.toString()

        return corrected.trim()
    }

    /**
     * Extract references like "John 3:16" or "Genesis 1:1-3" deterministically using Regex.
     */
    fun extractBibleReferences(transcript: String): String {
        if (transcript.isBlank()) return ""
        val refs = mutableSetOf<String>()
        val matcher = anyBookPattern.matcher(transcript)

        while (matcher.find()) {
            refs.add(formatReference(matcher))
        }

        return refs.joinToString(", ")
    }

    /**
     * Canonical form of one match of [fullNamePattern] / [anyBookPattern]:
     * "<full book name> <chapter>:<verse>[-<verse>]".
     */
    private fun formatReference(matcher: java.util.regex.Matcher): String {
        val matchedBook = matcher.group(1) ?: ""
        val chapter = matcher.group(2) ?: ""
        val startVerse = matcher.group(3) ?: ""
        val endVerse = matcher.group(4)

        // Exact lookup: the pattern already captured the whole book token.
        val book = when {
            bibleBooks.containsKey(matchedBook) -> matchedBook
            else -> bookAliases[matchedBook] ?: abbToFull[matchedBook] ?: matchedBook
        }

        return if (!endVerse.isNullOrBlank()) {
            "$book $chapter:$startVerse-$endVerse"
        } else {
            "$book $chapter:$startVerse"
        }
    }

    /**
     * Extracts theological proper nouns that actually appear in the transcript.
     */
    fun extractProperNouns(transcript: String): String {
        if (transcript.isBlank()) return ""
        val nouns = mutableSetOf<String>()
        for (noun in theologicalNouns) {
            if (transcript.contains(noun)) {
                nouns.add(noun)
            }
        }
        return nouns.joinToString(", ")
    }

    /**
     * Extract 5 to 7 key phrases/words from transcript based on frequency.
     */
    fun extractKeywords(transcript: String): String {
        if (transcript.isBlank()) return ""
        // Split by non-word characters
        val words = transcript.split(Regex("[^a-zA-Z가-힣]+"))
            .map { it.trim() }
            .filter { it.length >= 2 && !koreanStopwords.contains(it) }

        val frequencyMap = mutableMapOf<String, Int>()
        for (word in words) {
            frequencyMap[word] = frequencyMap.getOrDefault(word, 0) + 1
        }

        val sortedKeywords = frequencyMap.entries
            .sortedByDescending { it.value }
            .take(7)
            .map { it.key }

        return sortedKeywords.joinToString(", ")
    }

    /**
     * Generates a 3-4 sentence concise summary of the sermon.
     */
    fun generateSummary(title: String, transcript: String): String {
        if (transcript.isBlank()) return if (Locale.getDefault().language == "ko") "설교 내용이 없어 요약을 생성할 수 없습니다." else "No content to summarize."

        val sentences = transcript.split(Regex("(?<=[.?!])\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (sentences.size <= 4) {
            // A transcript without sentence punctuation is one long "sentence"; do not
            // hand the whole sermon back as its own summary.
            val joined = sentences.joinToString(" ")
            return if (joined.length > MAX_SHORT_SUMMARY_CHARS) {
                joined.take(MAX_SHORT_SUMMARY_CHARS).trimEnd() + "…"
            } else {
                joined
            }
        }

        // Homiletical Summary Rule:
        // Combine: First sentence (Hook), Longest sentence in the middle (Core Argument), Last sentence (Closing Call)
        val first = sentences.first()
        val last = sentences.last()

        val middleSentences = sentences.subList(1, sentences.size - 1)
        val longestMiddle = middleSentences.maxByOrNull { it.length } ?: ""
        
        // Find if there's any sentence with "바랍니다", "축원합니다", "합시다" (Action call)
        val actionCall = middleSentences.firstOrNull { 
            it.contains("바랍니다") || it.contains("축원합니다") || it.contains("합시다") || it.contains("기도합니다")
        }

        val isKo = Locale.getDefault().language == "ko"
        return if (isKo) {
            buildString {
                append("오늘 선포된 설교 「").append(title).append("」에서는 ")
                append(first.replace(Regex("^[\\s\"'“‘]+|[\\s\"'”’]+$"), "")).append(" ")
                if (longestMiddle.length > 10 && longestMiddle != first) {
                    append(longestMiddle).append(" ")
                }
                if (actionCall != null && actionCall != longestMiddle) {
                    append(actionCall).append(" ")
                } else {
                    append(last)
                }
            }.trim()
        } else {
            buildString {
                append("In the sermon \"").append(title).append("\", the message begins by highlighting that ")
                append(first.replace(Regex("^[\\s\"'“‘]+|[\\s\"'”’]+$"), "")).append(" ")
                if (longestMiddle.isNotEmpty() && longestMiddle != first) {
                    append("Furthermore, ").append(longestMiddle).append(" ")
                }
                append("Conclusively, ").append(last)
            }.trim()
        }
    }

    /**
     * Structural Outline in Markdown
     */
    fun generateSermonOutline(title: String, transcript: String, bibleRefs: String): String {
        val isKo = Locale.getDefault().language == "ko"
        if (transcript.isBlank()) {
            return if (isKo) "## 본문이 비어 있어 개요를 작성할 수 없습니다." else "## No outline available for empty text."
        }

        val paragraphs = transcript.split(Regex("\\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .let { all ->
                // An hour-long sermon has dozens of paragraphs. Fold neighbours together so
                // the outline stays something you can take in at a glance.
                if (all.size <= MAX_OUTLINE_POINTS) all
                else List(MAX_OUTLINE_POINTS) { k ->
                    all.subList(all.size * k / MAX_OUTLINE_POINTS, all.size * (k + 1) / MAX_OUTLINE_POINTS).joinToString(" ")
                }
            }

        val sentences = transcript.split(Regex("(?<=[.?!])\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val introductionText = sentences.take(2).joinToString(" ")
        val conclusionText = sentences.takeLast(2).joinToString(" ")

        // Everything below is lifted from the transcript. Nothing is added that the
        // preacher did not say — no stock commentary, no invented action points.
        return buildString {
            // Title
            append("# ").append(title).append("\n\n")

            // Key Scripture Block
            if (bibleRefs.isNotBlank()) {
                append(if (isKo) "> **오늘의 성경 본문**\n" else "> **Scripture**\n")
                bibleRefs.split(",").forEach { ref ->
                    append("> - ").append(ref.trim()).append("\n")
                }
                append("\n")
            }

            // Introduction
            append(if (isKo) "## 1. 설교 도입 (Introduction)\n" else "## 1. Introduction\n")
            append(if (isKo) "- **메시지 화두**: " else "- **Opening**: ").append(introductionText).append("\n\n")

            // Body
            append(if (isKo) "## 2. 설교 본론 (Sermon Body)\n" else "## 2. Sermon Body\n")
            if (paragraphs.size >= 2) {
                paragraphs.forEachIndexed { index, para ->
                    val cleanPara = para.replace("\n", " ").trim()
                    val coreSentence = cleanPara.split(Regex("(?<=[.?!])\\s+")).firstOrNull() ?: cleanPara.take(60)
                    append(if (isKo) "- **대지 " else "- **Point ").append(index + 1).append("**: ").append(coreSentence).append("\n")
                    val rest = cleanPara.substring(coreSentence.length).trim()
                    if (rest.isNotEmpty()) {
                        append(if (isKo) "  - *이어지는 내용*: " else "  - *Continues*: ")
                        append(rest.take(100).trim())
                        if (rest.length > 100) append("…")
                        append("\n")
                    }
                }
            } else {
                sentences.getOrNull(sentences.size / 2)?.let { middle ->
                    append(if (isKo) "- **대지 1 (핵심 메시지)**: " else "- **Point 1**: ").append(middle).append("\n")
                }
            }
            append("\n")

            // Conclusion
            append(if (isKo) "## 3. 결론 및 적용 (Conclusion & Application)\n" else "## 3. Conclusion\n")
            append(if (isKo) "- **결어 및 교훈**: " else "- **Closing**: ").append(conclusionText).append("\n")
        }
    }
}
