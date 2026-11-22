package dev.kosuke.routeline.core

/** Extracts stop codes explicitly referenced in service alert text (avoiding dates and years). */
object StopCodes {
    private val PHRASE_PATTERN = Regex(
        """\bstops?\b\s*+(?:#\s*+)?(\d{3,5}(?!\d)(?:\s*+(?:,|and|&)\s*+(?:stops?\s*+)?(?:#\s*+)?\d{3,5}(?!\d))*)""",
        RegexOption.IGNORE_CASE,
    )
    private val CODE_PATTERN = Regex("""(?<!\d)\d{3,5}(?!\d)""")

    fun find(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (phraseMatch in PHRASE_PATTERN.findAll(text)) {
            val span = phraseMatch.groupValues[1]
            for (codeMatch in CODE_PATTERN.findAll(span)) {
                seen.add(codeMatch.value)
            }
        }
        return seen.toList()
    }
}
