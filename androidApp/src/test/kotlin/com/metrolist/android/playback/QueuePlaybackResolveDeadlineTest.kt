package com.metrolist.android.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueuePlaybackResolveDeadlineTest {
    @Test
    fun automaticResolveRetainsThirtySecondQueueDeadline() =
        runTest {
            val budget = queuePlaybackResolveBudget(0L, null)
            val result =
                withQueuePlaybackResolveDeadline(budget.deadlineAtMs, { testScheduler.currentTime }) {
                    delay(31_000L)
                    "resolved"
                }

            assertNull(result)
            assertEquals(30_000L, testScheduler.currentTime)
        }

    @Test
    fun explicitSamsungOverrideAllowsRequestTimeAndThirtySecondPreRoll() =
        runTest {
            val budget = queuePlaybackResolveBudget(testScheduler.currentTime, "TVHTML5_SAMSUNG")
            val result =
                withQueuePlaybackResolveDeadline(budget.deadlineAtMs, { testScheduler.currentTime }) {
                    delay(5_000L)
                    delay(30_000L)
                    "resolved"
                }

            assertEquals("resolved", result)
            assertEquals(35_000L, testScheduler.currentTime)
            assertEquals(55_000L, budget.deadlineAtMs)
        }

    @Test
    fun otherExplicitClientsRetainTheNormalDeadline() =
        runTest {
            val budget = queuePlaybackResolveBudget(testScheduler.currentTime, "WEB_REMIX")
            val result =
                withQueuePlaybackResolveDeadline(budget.deadlineAtMs, { testScheduler.currentTime }) {
                    delay(31_000L)
                    "resolved"
                }

            assertNull(result)
            assertEquals(30_000L, testScheduler.currentTime)
        }

    @Test
    fun initialResolveIsBoundedByTheWholeQueueDeadline() =
        runTest {
            var resolveStarted = false

            val result =
                withQueuePlaybackResolveDeadline(
                    deadlineAtMs = 30_000L,
                    nowMs = { 0L },
                ) {
                    resolveStarted = true
                    delay(55_000L)
                    "resolved"
                }

            assertTrue(resolveStarted)
            assertNull(result)
            assertEquals(30_000L, testScheduler.currentTime)
        }

    @Test
    fun retryUsesOnlyTheTimeRemainingFromTheOriginalDeadline() =
        runTest {
            var nowMs = 0L
            withQueuePlaybackResolveDeadline(30_000L, { nowMs }) {
                delay(20_000L)
                nowMs = 20_000L
            }

            val result =
                withQueuePlaybackResolveDeadline(30_000L, { nowMs }) {
                    delay(20_000L)
                    "resolved"
                }

            assertNull(result)
            assertEquals(30_000L, testScheduler.currentTime)
        }

    @Test
    fun queueStartWaitsForTheConnectionAndRetriesOnNetworkChange() =
        runTest {
            val attempts = mutableListOf<Long>()
            val started =
                retryQueueStart(
                    nowMs = { testScheduler.currentTime },
                    shouldRetry = { true },
                    awaitNetworkChange = { delay(if (attempts.size == 3) 500L else 60_000L) },
                ) {
                    attempts += testScheduler.currentTime
                    attempts.size == 4
                }

            assertTrue(started)
            assertEquals(listOf(0L, 1_000L, 3_000L, 3_500L), attempts)
        }

    @Test
    fun queueStartGivesUpAfterItsLimitOrWhenPlaybackIsNoLongerWanted() =
        runTest {
            var attempts = 0
            var retry = false

            suspend fun start() =
                retryQueueStart({ testScheduler.currentTime }, { retry }, { delay(60_000L) }) {
                    attempts++
                    false
                }

            assertFalse(start())
            assertEquals(1, attempts)
            retry = true
            assertFalse(start())
            assertTrue(testScheduler.currentTime in 60_000L..70_000L)
        }
}
