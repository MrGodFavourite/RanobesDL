package app.ranobesdl.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighlightRangeMapperTest {

    @Test
    fun mapsExactRangeWhenNoLeadingWhitespace() {
        val raw = "First sentence. Second sentence."
        val range = HighlightRangeMapper.mapSentenceRange(raw, sentenceStart = 16, sentenceEnd = 32)
        assertEquals(16..31, range)
        assertEquals("Second sentence.", raw.substring(range!!.first, range.last + 1))
    }

    @Test
    fun shiftsRangeByLeadingWhitespaceOffset() {
        val raw = "   Hello world. Next line."
        // Trimmed plainText starts at "Hello", so "Next line." is at 13..23
        val range = HighlightRangeMapper.mapSentenceRange(raw, sentenceStart = 13, sentenceEnd = 23)
        assertEquals(16..25, range)
        assertEquals("Next line.", raw.substring(range!!.first, range.last + 1))
    }

    @Test
    fun clampsOutOfBoundsEndSafely() {
        val raw = "Short text."
        val range = HighlightRangeMapper.mapSentenceRange(raw, sentenceStart = 0, sentenceEnd = 999)
        assertEquals(0..10, range)
    }

    @Test
    fun returnsNullForInvalidOrEmptyInput() {
        assertNull(HighlightRangeMapper.mapSentenceRange("", 0, 5))
        assertNull(HighlightRangeMapper.mapSentenceRange("Hello", -1, 3))
        assertNull(HighlightRangeMapper.mapSentenceRange("Hello", 4, 4))
    }
}
