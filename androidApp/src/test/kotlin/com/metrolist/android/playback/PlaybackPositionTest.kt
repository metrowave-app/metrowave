package com.metrolist.android.playback

import com.metrolist.shared.playback.interpolatePlaybackPosition
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPositionTest {
    @Test
    fun staleLocalSampleStopsTheProgressBarFromContinuingOnItsOwn() {
        assertEquals(31_000L, interpolatePlaybackPosition(30_000L, 1_000L, 1f, 180_000L))
        assertEquals(31_500L, interpolatePlaybackPosition(30_000L, 1_500L, 1f, 180_000L))
        assertEquals(31_500L, interpolatePlaybackPosition(30_000L, 12_000L, 1f, 180_000L))
        assertEquals(31_500L, interpolatePlaybackPosition(30_000L, 60_000L, 1f, 180_000L))
    }

    @Test
    fun fastPlaybackStillClampsToDurationAndFreshSamplesCanResumeFromASeek() {
        assertEquals(180_000L, interpolatePlaybackPosition(178_000L, 1_500L, 2f, 180_000L))
        assertEquals(60_500L, interpolatePlaybackPosition(60_000L, 250L, 2f, 180_000L))
        assertEquals(12_000L, interpolatePlaybackPosition(12_000L, 250L, 1f, 0L))
    }

    @Test
    fun castRetainsTheReceiverClockExtrapolation() {
        assertEquals(42_000L, interpolatePlaybackPosition(30_000L, 12_000L, 1f, 180_000L, isCasting = true))
    }
}
