package com.metrolist.shared.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueueSearchTest {
    @Test
    fun matchesTitleAndArtistAcrossALargeQueueWithoutMergingDuplicates() {
        val filler = List(1_500) { track(it.toLong(), title = "Other song") }
        val first = track(1_500L, title = "Last Train", artist = "Midnight Lines")
        val second = first.copy(entryKey = 1_501L)
        val placeholder = first.copy(entryKey = -1L)
        val tracks = filler.take(200) + first + filler.drop(200) + second + placeholder

        val matches = queueSearchResults(tracks, "  TRAIN   midnight ")
        assertEquals(listOf(200, 1_501), matches.map { it.index })
        assertEquals(listOf(1_500L, 1_501L), matches.map { it.value.entryKey })
        assertTrue(queueSearchResults(tracks, "   ").isEmpty())
    }

    @Test
    fun jumpingUsesTheCurrentOccurrenceOrderAndAccountsForTheQueueHeading() {
        val first = track(1L, title = "Same song")
        val second = first.copy(entryKey = 2L)
        val other = track(3L, title = "Other song")
        val queued = listOf(first, second, other)
        val key = queueSearchResults(queued, "same").last().value.entryKey
        val reordered = listOf(second, other, first)

        assertEquals(2, queueSearchListIndex(queued, key, headerCount = 1))
        assertEquals(1, queueSearchListIndex(reordered, key, headerCount = 1))
        assertEquals(0, queueSearchListIndex(reordered, key, headerCount = 0))
        assertNull(queueSearchListIndex(listOf(first, other), key, headerCount = 1))
    }

    private fun track(
        key: Long,
        title: String,
        artist: String = "",
    ) = QueueTrack(
        id = title,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        duration = null,
        isExplicit = false,
        isLiked = false,
        isSaved = false,
        entryKey = key,
    )
}
