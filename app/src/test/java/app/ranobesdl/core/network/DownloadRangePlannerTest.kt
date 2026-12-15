package app.ranobesdl.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadRangePlannerTest {

    @Test
    fun startAtChapter1_plansFullRange() {
        val plan = DownloadRangePlanner.planRange(
            fromChapter = 1,
            toChapter = 50,
            remoteTotalChapters = 200,
        )
        assertEquals(1, plan?.fromChapter)
        assertEquals(50, plan?.toChapter)
        assertEquals((1..50).toList(), plan?.targets)
    }

    @Test
    fun startInMiddle_preservesChosenStartChapter() {
        val plan = DownloadRangePlanner.planRange(
            fromChapter = 150,
            toChapter = 300,
            remoteTotalChapters = 300,
        )
        assertEquals(150, plan?.fromChapter)
        assertEquals(300, plan?.toChapter)
        assertEquals(151, plan?.targets?.size)
        assertEquals(150, plan?.targets?.first())
    }

    @Test
    fun startAtLastChapter_plansSingleLastChapter() {
        val plan = DownloadRangePlanner.planRange(
            fromChapter = 250,
            toChapter = 250,
            remoteTotalChapters = 250,
        )
        assertEquals(250, plan?.fromChapter)
        assertEquals(250, plan?.toChapter)
        assertEquals(listOf(250), plan?.targets)
    }

    @Test
    fun customRange_clampsUpperBoundWithoutResettingStart() {
        val plan = DownloadRangePlanner.planRange(
            fromChapter = 150,
            toChapter = 999,
            remoteTotalChapters = 200,
        )
        assertEquals(150, plan?.fromChapter)
        assertEquals(200, plan?.toChapter)
        assertEquals((150..200).toList(), plan?.targets)
    }

    @Test
    fun invalidStartAboveTotal_returnsNullInsteadOfFallingBackTo1() {
        val plan = DownloadRangePlanner.planRange(
            fromChapter = 500,
            toChapter = 600,
            remoteTotalChapters = 200,
        )
        assertNull(plan)
    }

    @Test
    fun ascendingAndDescendingListSelection_resolvesSameChronologicalChapter() {
        // Total 300 chapters: chapter 150 is index 149 in ascending, index 150 in descending
        val asc = DownloadRangePlanner.resolveChapterNumberFromList(
            explicitChapterNumber = null,
            indexInDisplayedList = 149,
            totalChapters = 300,
            isDescending = false,
        )
        val desc = DownloadRangePlanner.resolveChapterNumberFromList(
            explicitChapterNumber = null,
            indexInDisplayedList = 150,
            totalChapters = 300,
            isDescending = true,
        )
        assertEquals(150, asc)
        assertEquals(150, desc)
    }

    @Test
    fun cancelThenResume_skipsAlreadyDownloadedAndContinuesFromFirstMissingInRange() {
        val targets = (150..200).toList()
        // Chapters 150..174 were downloaded before cancel/pause
        val cached = (150..174).toSet()
        val partition = DownloadRangePlanner.partitionResumeRange(targets, cached)

        assertEquals(25, partition.initialDoneCount)
        assertEquals(175, partition.firstPendingChapter)
        assertEquals((150..174).toList(), partition.alreadyCached)
        assertEquals((175..200).toList(), partition.pendingToDownload)
    }
}
