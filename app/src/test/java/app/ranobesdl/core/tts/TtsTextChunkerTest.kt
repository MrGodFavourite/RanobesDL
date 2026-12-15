package app.ranobesdl.core.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsTextChunkerTest {

    @Test
    fun keepsShortTextInSingleChunk() {
        val chunks = TtsTextChunker.split("Hello world. This is a test.", maxLength = 200)
        assertEquals(listOf("Hello world. This is a test."), chunks)
    }

    @Test
    fun splitsLongTextWithinLimitAtSentenceBoundaries() {
        val sentence = "The ancient cultivator meditated quietly beneath the moonlight. "
        val longParagraph = sentence.repeat(10)
        val chunks = TtsTextChunker.split(longParagraph, maxLength = 160)
        assertTrue(chunks.size >= 4)
        chunks.forEach { chunk ->
            assertTrue("Chunk exceeded limit: ${chunk.length}", chunk.length <= 160)
        }
    }

    @Test
    fun hardSplitsOverlongSingleSentence() {
        val noPunctuation = ("word ".repeat(60)).trim()
        val chunks = TtsTextChunker.split(noPunctuation, maxLength = 120)
        assertTrue(chunks.size >= 3)
        chunks.forEach { assertTrue(it.length <= 120) }
    }
}
