package app.ranobesdl.core.tts

/**
 * A single speakable sentence (or clause chunk if a sentence exceeds Android's
 * `TextToSpeech.getMaxSpeechInputLength()`) mapped back to its exact character range
 * `[startChar, endChar)` inside the source paragraph's `plainText` so the reader can
 * highlight the exact sentence currently being read.
 */
data class TtsSentence(
    val blockIndex: Int,
    val startChar: Int,
    val endChar: Int,
    val speakText: String,
)

/**
 * Splits paragraph text into fast-starting sentences or length-bounded chunks.
 * Ported and adapted from QuickNovel's `TTSHelper.ttsParseText` with strict
 * `maxSpeechInputLength` enforcement and exact character-span mapping.
 */
object TtsTextChunker {

    private val SENTENCE_END = Regex("""(?<=[.!?。！？])\s+""")

    // Characters that should be replaced with spaces in spoken output (mirrors QuickNovel)
    private val REPLACE_WITH_SPACE =
        Regex("[-<>_^«»「」—–¿*~【】〈〉❬❭〈〉❰❱《》〚〛⟦⟧〘〙❲❳❴❵\\[\\]\u200C]")

    private val SENTENCE_TERMINATOR = Regex("[.\n;?:!‽।॥。！？]")
    private val SENTENCE_START =
        Regex("[^-<>_^/\\\\|()«»「」—–¿*~【】〈〉❬❭〈〉❰❱《》〚〛⟦⟧〘〙❲❳❴❵\\[\\]\u200C .\n\"'’‘“”…,]")

    // Length-preserving pre-pass rules so character indices remain 1:1 with the original text
    private val PRE_PASS_RULES = listOf(
        Regex("\\.([A-Za-z])") to ",$1",
        Regex("([.:])([0-9])") to ",$2",
        Regex("(^|[ \"“‘'])(Dr|Mr|Mrs|Ms|St)\\. ([A-Z])") to "$1$2, $3",
    )

    private fun isSpeakable(msg: String): Boolean = msg.any { it.isLetterOrDigit() }

    /**
     * Splits a single paragraph into ordered [TtsSentence] items for sentence-level
     * TTS playback, gapless pre-queuing, and exact sentence highlighting.
     */
    fun splitIntoSentences(
        text: String,
        blockIndex: Int,
        maxLength: Int = 3500,
    ): List<TtsSentence> {
        if (text.isBlank()) return emptyList()
        val limit = maxLength.coerceAtLeast(100)

        var cleanText = text
        for ((regex, replacement) in PRE_PASS_RULES) {
            val candidate = cleanText.replace(regex, replacement)
            if (candidate.length == text.length) {
                cleanText = candidate
            }
        }

        val sentences = mutableListOf<TtsSentence>()
        var cursor = 0
        while (cursor < text.length) {
            val startMatch = SENTENCE_START.find(cleanText, cursor) ?: break
            val start = startMatch.range.last
            if (start >= text.length) break

            val endMatch = SENTENCE_TERMINATOR.find(cleanText, start)
            var end = endMatch?.range?.last?.plus(1) ?: text.length
            if (end > text.length) end = text.length

            // Include trailing closing quotes/brackets in the highlighted span
            while (end < text.length && text[end] in charArrayOf('"', '\'', '”', '’', ')', ']', '»', '」')) {
                end++
            }

            emitSpanChunks(
                source = text,
                blockIndex = blockIndex,
                start = start,
                end = end,
                limit = limit,
                out = sentences,
            )

            cursor = end
            while (cursor < text.length && text[cursor].isWhitespace()) {
                cursor++
            }
        }

        // Fallback if text had speakable characters skipped by strict start regex
        if (sentences.isEmpty() && isSpeakable(text)) {
            emitSpanChunks(
                source = text,
                blockIndex = blockIndex,
                start = 0,
                end = text.length,
                limit = limit,
                out = sentences,
            )
        }

        return sentences
    }

    private fun emitSpanChunks(
        source: String,
        blockIndex: Int,
        start: Int,
        end: Int,
        limit: Int,
        out: MutableList<TtsSentence>,
    ) {
        var segStart = start
        while (segStart < end) {
            while (segStart < end && source[segStart].isWhitespace()) segStart++
            if (segStart >= end) break

            val remainingLen = end - segStart
            val segEnd = if (remainingLen <= limit) {
                end
            } else {
                val window = source.substring(segStart, segStart + limit)
                val cut = listOf(
                    window.lastIndexOf("; "),
                    window.lastIndexOf(", "),
                    window.lastIndexOf(' '),
                ).firstOrNull { it > limit / 3 } ?: limit
                segStart + cut
            }

            var trimmedEnd = segEnd
            while (trimmedEnd > segStart && source[trimmedEnd - 1].isWhitespace()) {
                trimmedEnd--
            }

            if (trimmedEnd > segStart) {
                val raw = source.substring(segStart, trimmedEnd)
                val spoken = raw
                    .replace(REPLACE_WITH_SPACE, " ")
                    .replace("...", " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (isSpeakable(spoken)) {
                    out += TtsSentence(
                        blockIndex = blockIndex,
                        startChar = segStart,
                        endChar = trimmedEnd,
                        speakText = spoken,
                    )
                }
            }
            segStart = segEnd
        }
    }

    /**
     * Packs sentences into chunks guaranteed to stay within `maxLength`.
     */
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
