package com.metrolist.shared.api

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import meow.nyx.spotlib.TrackItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpotifyRecordingMatcherTest {
    private val track =
        TrackItem(
            uri = "spotify:track:example",
            name = "Northern Lights",
            artists = listOf("Main Artist", "Guest Artist"),
            durationMs = 202_000,
        )

    @Test
    fun rejectsDifferentArtistsVersionsAndDurations() {
        assertNull(
            SpotifyRecordingMatcher.closest(
                track,
                listOf(
                    song("cover", artist = "Other Artist"),
                    song("live", title = "Northern Lights (Live)"),
                    song("remix", title = "Northern Lights [Remix]"),
                    song("extended", duration = 225),
                ),
            ),
        )
    }

    @Test
    fun matchesFeaturedArtistCreditsInEitherOrder() {
        val match =
            song("matched", title = "Northern Lights (feat. Guest Artist)", artist = "Guest Artist")
                .copy(artists = listOf(ArtistTiny(null, "Guest Artist"), ArtistTiny(null, "Main Artist")))
        assertEquals(
            match,
            SpotifyRecordingMatcher.closest(track, listOf(song("unavailable").copy(isUnavailable = true), match)),
        )
    }

    private fun song(
        id: String,
        title: String = track.name,
        artist: String = track.artists.first(),
        duration: Long = 202,
    ): SongItem =
        SongItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny(null, artist)),
            album = null,
            duration = duration,
        )
}
