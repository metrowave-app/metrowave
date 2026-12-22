package com.metrolist.shared.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals

class QueueActionsTest {
    @Test
    fun separatesUpcomingTracksFromHistoryAndCurrentTrackInOrder() {
        val plan =
            planQueueActions(
                listOf(entry(6, "played"), entry(2, "current"), entry(-1, "suggestion"), entry(9, "first"), entry(3, "next")),
                currentKey = 2,
            )
        assertEquals(listOf(6L, 2L, 9L, 3L), plan.all.toList())
        assertEquals(listOf(9L, 3L), plan.upcoming.toList())
        assertEquals(emptySet(), plan.duplicates)
    }

    @Test
    fun selectsOnlyRemovableUpcomingCopiesWithoutRemovingFirstOccurrences() {
        val plan =
            planQueueActions(
                listOf(
                    entry(1, "played"),
                    entry(2, "current"),
                    entry(3, "current"),
                    entry(4, "next"),
                    entry(5, "next", canRemove = false),
                    entry(6, "next"),
                    entry(7, "played"),
                ),
                currentKey = 2,
            )
        assertEquals(setOf(3L, 6L), plan.duplicates)
    }

    @Test
    fun aMissingCurrentTrackDoesNotTreatTheWholeQueueAsUpcoming() {
        val entries = listOf(entry(1, "song"), entry(2, "song"))
        for (currentKey in listOf(null, 99L)) {
            val plan = planQueueActions(entries, currentKey)
            assertEquals(setOf(1L, 2L), plan.all)
            assertEquals(emptySet(), plan.upcoming)
            assertEquals(emptySet(), plan.duplicates)
        }
    }

    @Test
    fun savesOnlyQueuedRecommendationsAfterCurrentInPlaybackOrder() {
        val history = queueTrack(key = 90L, index = 0, generated = true)
        val current = queueTrack(key = 5L, index = 1, generated = true)
        val manual = queueTrack(key = 22L, index = 3, generated = false)
        val recommended = queueTrack(key = 12L, index = 2, generated = true)
        val repeated = recommended.copy(entryKey = 4L, queueIndex = 4)
        val preview = queueTrack(key = -3L, index = 5, generated = true)

        val presented = listOf(history, current, manual, repeated, preview, recommended)

        assertEquals(listOf(12L, 4L), planRecommendationSave(presented, current.entryKey).toList())
        assertEquals(listOf(4L), planRecommendationSave(presented, manual.entryKey).toList())
        assertEquals(emptySet(), planRecommendationSave(presented, repeated.entryKey))
        assertEquals(emptySet(), planRecommendationSave(presented, 99L))
        assertEquals(emptySet(), planRecommendationSave(presented, preview.entryKey))
    }

    private fun queueTrack(
        key: Long,
        index: Int,
        generated: Boolean,
    ) = QueueTrack(
        id = "song-$key",
        title = "Song",
        artist = "Artist",
        thumbnailUrl = null,
        duration = null,
        isExplicit = false,
        isLiked = false,
        isSaved = false,
        isGenerated = generated,
        queueIndex = index,
        entryKey = key,
    )

    private fun entry(
        key: Long,
        id: String,
        canRemove: Boolean = true,
    ) = QueueActionEntry(key, id, canRemove)
}
