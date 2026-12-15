package app.ranobesdl.core.tts

/**
 * Splits long paragraph text into utterance chunks guaranteed to stay within
 * Android's `TextToSpeech.getMaxSpeechInputLength()` while preferring sentence
 * and clause boundaries so speech cadence remains natural.
 */
object TtsTextChunker {

    private val SENTENCE_END = Regex("""(?<=[.!?。！？])\s+""")

    fun split(text: String, maxLength: Int = 3500): List<String> {
        val cleaned = text.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        val limit = maxLength.coerceAtLeast(100)
        if (cleaned.length <= limit) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        val sentences = SENTENCE_END.split(cleaned).filter { it.isNotBlank() }
        val buffer = StringBuilder()

        fun flushBuffer() {
            val s = buffer.toString().trim()
            if (s.isNotEmpty()) chunks += s
            buffer.clear()
        }

        for (sentence in sentences) {
            if (sentence.length > limit) {
                flushBuffer()
                chunks += hardSplitAtBoundary(sentence, limit)
                continue
            }
            if (buffer.isEmpty()) {
                buffer.append(sentence)
            } else if (buffer.length + 1 + sentence.length <= limit) {
                buffer.append(' ').append(sentence)
            } else {
                flushBuffer()
                buffer.append(sentence)
            }
        }
        flushBuffer()
        return chunks
    }

    private fun hardSplitAtBoundary(text: String, limit: Int): List<String> {
        val result = mutableListOf<String>()
        var remaining = text.trim()
        while (remaining.length > limit) {
            val window = remaining.substring(0, limit)
            val cut = listOf(
                window.lastIndexOf("; "),
                window.lastIndexOf(", "),
                window.lastIndexOf(' '),
            ).firstOrNull { it > limit / 3 } ?: limit

            val head = remaining.substring(0, cut).trim()
            if (head.isNotEmpty()) result += head
            remaining = remaining.substring(cut).trimStart(' ', ',', ';')
        }
        if (remaining.isNotEmpty()) result += remaining
        return result
    }
}
