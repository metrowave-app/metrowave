package com.metrolist.android.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarAutoPlayGuardTest {
    private var now = 1_000L
    private val guard = CarAutoPlayGuard { now }

    @Test
    fun playRightAfterConnectingIsBlockedOnlyWhenNothingWasPlaying() {
        assertFalse(guard.blocksPlay(playWhenReady = false, resumeAllowed = false))

        guard.onCarConnected()

        assertTrue(guard.blocksPlay(playWhenReady = false, resumeAllowed = false))
        assertFalse(guard.blocksPlay(playWhenReady = false, resumeAllowed = true))
        assertFalse(guard.blocksPlay(playWhenReady = true, resumeAllowed = false))
    }

    @Test
    fun playWorksAgainAfterTheConnectionWindow() {
        guard.onCarConnected()
        now += 10_000L

        assertFalse(guard.blocksPlay(playWhenReady = false, resumeAllowed = false))
    }
}
