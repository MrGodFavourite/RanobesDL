package app.ranobesdl.core.network

/**
 * Pure-JVM planner for download chapter ranges, sort-order-safe chapter number resolution,
 * and cancel/pause resume partitioning.
 */
object DownloadRangePlanner {

    data class PlannedRange(
        val targets: List<Int>,
        val fromChapter: Int,
        val toChapter: Int,
    )

    data class ResumePartition(
        val alreadyCached: List<Int>,
        val pendingToDownload: List<Int>,
    ) {
        val initialDoneCount: Int get() = alreadyCached.size
        val firstPendingChapter: Int? get() = pendingToDownload.firstOrNull()
    }

    /**
     * Builds the exact ordered, deduplicated list of 1-based chronological chapter numbers to download.
     * Never resets a user-chosen [fromChapter] back to 1.
     */
    fun planRange(
        fromChapter: Int,
        toChapter: Int,
        explicitChapters: List<Int>? = null,
        remoteTotalChapters: Int,
    ): PlannedRange? {
        if (remoteTotalChapters <= 0) return null

        val explicit = explicitChapters
            ?.filter { it in 1..remoteTotalChapters }
            ?.distinct()
            ?.sorted()
            ?.takeIf { it.isNotEmpty() }

        val targets = explicit ?: run {
            if (fromChapter < 1 || fromChapter > remoteTotalChapters) return null
            val clampedTo = toChapter.coerceIn(fromChapter, remoteTotalChapters)
            (fromChapter..clampedTo).toList()
        }

        if (targets.isEmpty()) return null
        return PlannedRange(
            targets = targets,
            fromChapter = targets.first(),
            toChapter = targets.last(),
        )
    }

    /**
     * Resolves a chapter's true 1-based chronological number (1 = oldest) from a UI list row,
     * regardless of whether the list is displayed newest-first (descending) or oldest-first (ascending).
     */
    fun resolveChapterNumberFromList(
        explicitChapterNumber: Int?,
        indexInDisplayedList: Int,
        totalChapters: Int,
        isDescending: Boolean,
    ): Int {
        if (explicitChapterNumber != null && explicitChapterNumber >= 1) {
            return explicitChapterNumber
        }
        val safeTotal = totalChapters.coerceAtLeast(1)
        val safeIndex = indexInDisplayedList.coerceIn(0, safeTotal - 1)
        return if (isDescending) {
            (safeTotal - safeIndex).coerceIn(1, safeTotal)
        } else {
            (safeIndex + 1).coerceIn(1, safeTotal)
        }
    }

    /**
     * Splits [targetNumbers] into already-cached chapters (which can be reused locally without
     * network requests) and pending chapters that still need to be downloaded, preserving order
     * so resume continues from the first not-yet-downloaded chapter in the chosen range.
     */
    fun partitionResumeRange(
        targetNumbers: List<Int>,
        cachedChapterNumbers: Set<Int>,
    ): ResumePartition {
        val already = ArrayList<Int>(targetNumbers.size)
        val pending = ArrayList<Int>(targetNumbers.size)
        for (num in targetNumbers) {
            if (num in cachedChapterNumbers) {
                already += num
            } else {
                pending += num
            }
        }
        return ResumePartition(alreadyCached = already, pendingToDownload = pending)
    }
}
