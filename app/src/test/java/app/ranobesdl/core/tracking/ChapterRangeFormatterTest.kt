package app.ranobesdl.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterRangeFormatterTest {

    @Test
    fun formatsRangesWithGapsCorrectly() {
        val chapters = (1..200).toList() + (251..300).toList() + listOf(305)
        assertEquals("1–200, 251–300, 305", ChapterRangeFormatter.format(chapters))
    }

    @Test
    fun handlesEmptyAndUnsortedDuplicates() {
        assertEquals("None", ChapterRangeFormatter.format(emptyList()))
        assertEquals("2–4, 8", ChapterRangeFormatter.format(listOf(4, 2, 3, 8, 2)))
    }

    @Test
    fun computesMissingGapRanges() {
        val downloaded = (1..5).toList() + (9..10).toList()
        val missing = ChapterRangeFormatter.missingRanges(downloaded, totalChapters = 12)
        assertEquals(listOf(6..8, 11..12), missing)
    }
}
