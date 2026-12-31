package io.pulpit.ink.data.repository

import io.pulpit.ink.data.api.TimedText
import io.pulpit.ink.data.voice.VoiceInk

/** 지금 글로 옮기고 있는 설교의 모습. 받아 적은 만큼만 담고, 꾸며 낸 진행률은 넣지 않는다. */
data class Writing(
    val stage: Stage,
    /** 받아 적은 만큼(0~100). */
    val percent: Int = 0,
    /** 녹음의 어디까지 옮겼는지(초). */
    val second: Double = 0.0,
    /** 방금 받아 적은 문장들. 정리하기 전이라 끝나면 조금 달라질 수 있다. */
    val lines: List<TimedText> = emptyList(),
    /** 새로 그은 목소리 붓줄. 이미 있던 녹음이면 null이고 파일에서 읽는다. */
    val ink: VoiceInk? = null,
) {
    enum class Stage { OPENING, WRITING, SORTING }

    companion object { const val KEPT_LINES = 24 }
}
