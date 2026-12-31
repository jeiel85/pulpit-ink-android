package io.pulpit.ink.data.text

import io.pulpit.ink.data.model.SermonSegment

/** 받아 적은 조각들을 읽기 좋은 문단으로 묶는다. 말을 길게 쉰 데서, 또는 너무 길어지면 문장이 끝난 데서 나눈다. */
object Paragraphs {
    private const val REST = 1.2
    private const val ENOUGH = 120
    private const val LONG = 340
    private const val TOO_LONG = 560
    private const val ENDS = ".?!。？！…\"”'’"

    fun of(segments: List<SermonSegment>): List<List<SermonSegment>> {
        val all = ArrayList<List<SermonSegment>>()
        var now = ArrayList<SermonSegment>(); var length = 0
        for (s in segments) {
            val before = now.lastOrNull()
            if (before != null) {
                val rested = s.startSec - before.endSec > REST
                val ended = before.text.trimEnd().lastOrNull()?.let { it in ENDS } == true
                if (rested && length >= ENOUGH || ended && length >= LONG || length >= TOO_LONG) { all.add(now); now = ArrayList(); length = 0 }
            }
            now.add(s); length += s.text.length
        }
        if (now.isNotEmpty()) all.add(now)
        return all
    }

    /** 개요와 요약을 뽑을 글. 문단 사이는 빈 줄이다. */
    fun text(segments: List<SermonSegment>): String = of(segments).joinToString("\n\n") { p -> p.joinToString(" ") { it.text.trim() } }
}
