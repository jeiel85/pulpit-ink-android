package io.pulpit.ink.data.api

/** One stretch of recognized speech and where it sits in the recording, in seconds. */
data class TimedText(
    val startSec: Double,
    val endSec: Double,
    val text: String
)

/** Decodes the output of [WhisperLib.transcribeSegments]. */
object WhisperSegments {

    /**
     * @param raw UTF-8 bytes, one line per segment: `<t0>\t<t1>\t<text>`, t0/t1 in
     *   centiseconds from the start of the transcribed buffer.
     * @param offsetSec where that buffer starts within the whole recording.
     */
    fun parse(raw: ByteArray, offsetSec: Double = 0.0): List<TimedText> =
        parse(String(raw, Charsets.UTF_8), offsetSec)

    fun parse(raw: String, offsetSec: Double = 0.0): List<TimedText> {
        val out = ArrayList<TimedText>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val parts = line.split('\t', limit = 3)
            val t0 = parts.getOrNull(0)?.trim()?.toLongOrNull()
            val t1 = parts.getOrNull(1)?.trim()?.toLongOrNull()
            if (parts.size < 3 || t0 == null || t1 == null) {
                // Not the expected shape. Keep the words rather than lose speech:
                // attach them to the previous segment, or start one at the offset.
                val stray = line.trim()
                if (out.isNotEmpty()) {
                    val last = out.removeAt(out.lastIndex)
                    out.add(last.copy(text = "${last.text} $stray"))
                } else {
                    out.add(TimedText(offsetSec, offsetSec, stray))
                }
                continue
            }
            val text = parts[2].trim()
            if (text.isEmpty()) continue
            val startCs = t0.coerceAtLeast(0L)
            val endCs = t1.coerceAtLeast(startCs)
            out.add(TimedText(offsetSec + startCs / 100.0, offsetSec + endCs / 100.0, text))
        }
        return out
    }
}
