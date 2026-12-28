package com.metrolist.shared.youtube.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class StreamExpiryTest {
    private val now = Instant.fromEpochSeconds(1_800_000_000)

    @Test
    fun keepsFutureDeadline() {
        assertEquals(now + 6.hours, plausibleStreamExpiry(now + 6.hours, now))
    }

    @Test
    fun ignoresDeadlineAlreadyPassedOnAFastClock() {
        assertNull(plausibleStreamExpiry(now - 1.hours, now))
        assertNull(plausibleStreamExpiry(null, now))
    }
}
