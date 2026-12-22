package com.metrolist.shared.playback

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ArtistSpreadShuffleTest {
    private val songs = listOf("a1", "a2", "a3", "a4", "b1", "b2", "c1", "c2")

    @Test
    fun keepsArtistsApartWhenPossible() {
        repeat(200) { seed ->
            val result = songs.shuffledSpreadingArtists(random = Random(seed)) { it.take(1) }

            assertEquals(songs.sorted(), result.sorted())
            assertTrue(result.zipWithNext().none { (left, right) -> left[0] == right[0] }, "$result")
        }
    }

    @Test
    fun doesNotStartWithTheArtistJustHeard() {
        repeat(200) { seed ->
            val result = songs.shuffledSpreadingArtists(previous = "b", random = Random(seed)) { it.take(1) }

            assertNotEquals('b', result.first()[0])
        }
    }

    @Test
    fun keepsEverySongWhenOneArtistDominates() {
        val dominated = listOf("a1", "a2", "a3", "b1")

        assertEquals(dominated, dominated.shuffledSpreadingArtists(random = Random(1)) { it.take(1) }.sorted())
        assertEquals(emptyList(), emptyList<String>().shuffledSpreadingArtists { it })
    }
}
