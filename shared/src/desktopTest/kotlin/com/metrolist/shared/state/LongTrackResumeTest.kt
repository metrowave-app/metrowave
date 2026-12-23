package com.metrolist.shared.state

import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** Reads the shared settings, which Android host tests have no context for. */
class LongTrackResumeTest {
    @Test
    fun longTracksResumeLikeEpisodesAndShortOnesStartOver() {
        fun track(duration: Long) = SongItem("track", "Track", null, emptyList(), null, duration)

        assertEquals(120_000L, podcastResumePosition(track(7200), 120_000L))
        assertEquals(0L, podcastResumePosition(track(600), 120_000L))
    }
}
