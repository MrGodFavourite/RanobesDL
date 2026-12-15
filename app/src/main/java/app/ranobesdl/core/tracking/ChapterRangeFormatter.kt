package app.ranobesdl.core.tracking

/**
 * Formats sets of chapter numbers into compact human-readable ranges including gaps
 * (e.g. "1–200, 251–300") and computes missing gap intervals for one-tap filling.
 */
object ChapterRangeFormatter {

    fun toRanges(chapterNumbers: Collection<Int>): List<IntRange> {
        val sorted = chapterNumbers.filter { it > 0 }.distinct().sorted()
        if (sorted.isEmpty()) return emptyList()

        val result = mutableListOf<IntRange>()
        var start = sorted[0]
        var prev = sorted[0]

        for (i in 1 until sorted.size) {
            val current = sorted[i]
            if (current == prev + 1) {
                prev = current
            } else {
                result += start..prev
                start = current
                prev = current
            }
        }
        result += start..prev
        return result
    }

    fun format(chapterNumbers: Collection<Int>): String {
        val ranges = toRanges(chapterNumbers)
        if (ranges.isEmpty()) return "None"
        return ranges.joinToString(", ") { range ->
            if (range.first == range.last) "${range.first}" else "${range.first}–${range.last}"
        }
    }

    /**
     * Finds contiguous missing chapter intervals within 1..[totalChapters].
     */
    fun missingRanges(downloadedNumbers: Collection<Int>, totalChapters: Int): List<IntRange> {
        if (totalChapters <= 0) return emptyList()
        val downloaded = downloadedNumbers.toHashSet()
        val missing = (1..totalChapters).filter { it !in downloaded }
        return toRanges(missing)
    }
}
