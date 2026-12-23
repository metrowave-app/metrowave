package com.metrolist.shared.api

import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchFallbackTest {
    private fun song(
        id: String,
        title: String,
        duration: Long,
    ) = SongItem(id = id, title = title, artists = emptyList(), thumbnail = "", album = null, duration = duration)

    @Test
    fun dropsSongsSoundCloudAlreadyHas() {
        val soundCloud = listOf(song("a", "Artist - Night Drive", 200L))
        val youtube = listOf(song("b", "Night Drive", 203L), song("c", "Night Drive", 320L), song("d", "Other Song", 200L))

        assertEquals(listOf("c", "d"), songsMissingFrom(youtube, soundCloud).map { it.id })
    }
}
