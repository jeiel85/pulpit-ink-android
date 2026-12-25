package io.pulpit.ink.data.text

/** Builds the plain text handed to other apps by "share". */
object SermonShareText {

    /**
     * Sections that have nothing in them are left out — a sermon that has not been
     * transcribed yet shares its title only. Headings come from the caller so they follow
     * the app language.
     */
    fun build(
        title: String,
        summary: String?,
        outline: String?,
        transcriptParagraphs: List<String>,
        summaryHeading: String,
        outlineHeading: String,
        transcriptHeading: String
    ): String {
        val sections = ArrayList<String>()
        sections.add(title.trim())

        summary?.trim()?.takeIf { it.isNotEmpty() }?.let {
            sections.add("[$summaryHeading]\n$it")
        }
        outline?.trim()?.takeIf { it.isNotEmpty() }?.let {
            sections.add("[$outlineHeading]\n$it")
        }
        val transcript = transcriptParagraphs
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
        if (transcript.isNotEmpty()) {
            sections.add("[$transcriptHeading]\n$transcript")
        }
        return sections.filter { it.isNotEmpty() }.joinToString("\n\n")
    }
}
