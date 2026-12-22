package com.metrolist.android.viewmodels

import androidx.lifecycle.ViewModelStore
import com.metrolist.shared.db.HistoryAlbumStatistic
import com.metrolist.shared.db.HistoryArtistStatistic
import com.metrolist.shared.db.HistoryStatGroup
import com.metrolist.shared.db.HistoryStatisticsSnapshot
import com.metrolist.shared.db.HistoryTotals
import com.metrolist.shared.ui.statistics.StatisticsDateRange
import com.metrolist.shared.ui.statistics.StatisticsPeriodMode
import com.metrolist.shared.ui.statistics.StatisticsRanking
import com.metrolist.shared.ui.statistics.epochRange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {
    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.parse("2024-07-18T12:00:00Z")
        }

    private fun snapshot(plays: Int = 0) =
        HistoryStatisticsSnapshot(emptyList(), emptyList(), emptyList(), HistoryTotals(plays, 0), emptyList(), emptyList())

    @Test
    fun periodModeAndCustomSelectionReachTheQueriesAndSurviveRefresh() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val store = ViewModelStore()
            val queries = mutableListOf<Pair<Long, Long>>()
            try {
                val model =
                    StatsViewModel({ start, end ->
                        queries += start to end
                        snapshot()
                    }, { emptyList() }, { emptyList() }, clock)
                store.put("statistics", model)
                advanceUntilIdle()
                model.setMode(StatisticsPeriodMode.CALENDAR)
                model.setPeriod(StatsPeriod.THREE_MONTHS)
                advanceUntilIdle()
                assertEquals(StatsPeriod.THREE_MONTHS.epochRange(clock = clock, mode = StatisticsPeriodMode.CALENDAR), queries.last())
                val dates = StatisticsDateRange(LocalDate(2024, 2, 1), LocalDate(2024, 2, 29))
                model.setPeriod(StatsPeriod.THREE_MONTHS, dates)
                advanceUntilIdle()
                assertEquals(dates.epochRange(), queries.last())
                assertEquals(dates, model.uiState.value.dateRange)
                model.refreshStats()
                advanceUntilIdle()
                assertEquals(dates.epochRange(), queries.last())
                model.setPeriod(StatsPeriod.MONTH)
                advanceUntilIdle()
                assertNull(model.uiState.value.dateRange)
                assertEquals(StatisticsPeriodMode.CALENDAR, model.uiState.value.mode)
                assertEquals(StatsPeriod.MONTH.epochRange(clock = clock, mode = StatisticsPeriodMode.CALENDAR), queries.last())
                model.setPeriod(StatsPeriod.MONTH, dates)
                advanceUntilIdle()
                model.setMode(StatisticsPeriodMode.CONTINUOUS)
                advanceUntilIdle()
                assertNull(model.uiState.value.dateRange)
                assertEquals(StatsPeriod.MONTH.epochRange(clock = clock), queries.last())
                assertFalse(model.uiState.value.isLoading)
            } finally {
                store.clear()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun switchingModeCancelsOldRequestsAndRetainsTheSnapshotDuringRefresh() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val store = ViewModelStore()
            val pending = CompletableDeferred<HistoryStatisticsSnapshot>()
            var call = 0
            try {
                val model =
                    StatsViewModel({ _, _ ->
                        when (++call) {
                            1 -> snapshot(5)
                            2 -> pending.await()
                            else -> snapshot(9)
                        }
                    }, { emptyList() }, { emptyList() }, clock)
                store.put("statistics", model)
                advanceUntilIdle()
                model.setPeriod(StatsPeriod.YEAR)
                runCurrent()
                assertTrue(model.uiState.value.isLoading)
                assertTrue(model.uiState.value.hasLoaded)
                assertEquals(5, model.uiState.value.totalScrobbles)
                model.setMode(StatisticsPeriodMode.CALENDAR)
                advanceUntilIdle()
                pending.complete(snapshot(1))
                advanceUntilIdle()
                assertEquals(9, model.uiState.value.totalScrobbles)
                assertEquals(StatisticsPeriodMode.CALENDAR, model.uiState.value.mode)
                assertFalse(model.uiState.value.isLoading)
            } finally {
                store.clear()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun rankingUsesMeasuredTimeAcrossListsAndPlaybackWithoutReloading() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val store = ViewModelStore()
            val ordinary = track("often", 9, 20_000)
            val long = track("long", 2, 170_000)
            val unknown = track("unknown", 12, 0)
            val songs = listOf(unknown, ordinary, long)
            val albums =
                songs.map { HistoryAlbumStatistic(it.title, it.artists, null, it.playCount, it.playTimeMs) }
            val artists =
                songs.map { HistoryArtistStatistic(it.title, it.playCount, it.playTimeMs, null) }
            var queries = 0
            var requestedForPlayback = emptyList<HistoryStatGroup>()
            try {
                val model =
                    StatsViewModel({ _, _ ->
                        queries++
                        snapshot(23).copy(songs = songs, artists = artists, albums = albums, totals = HistoryTotals(23, 190_000))
                    }, { emptyList() }, {
                        requestedForPlayback = it
                        emptyList()
                    }, clock)
                store.put("stats", model)
                advanceUntilIdle()
                assertEquals(songs, model.uiState.value.topSongs)
                model.setRanking(StatisticsRanking.LISTENING_TIME)
                assertEquals(listOf(long, ordinary, unknown), model.uiState.value.topSongs)
                assertEquals(
                    listOf("long", "often", "unknown"),
                    model.uiState.value.topArtists
                        .map { it.name },
                )
                assertEquals(
                    listOf("long", "often", "unknown"),
                    model.uiState.value.topAlbums
                        .map { it.name },
                )
                assertEquals(23, model.uiState.value.totalScrobbles)
                assertEquals(190_000L, model.uiState.value.totalTimeMs)
                assertEquals(1, queries)
                model.rankedSongs()
                assertEquals(listOf(long, ordinary, unknown), requestedForPlayback)
                model.setPeriod(StatsPeriod.MONTH)
                advanceUntilIdle()
                assertEquals(StatisticsRanking.LISTENING_TIME, model.uiState.value.ranking)
                assertEquals(
                    long,
                    model.uiState.value.topSongs
                        .first(),
                )
                model.setRanking(StatisticsRanking.PLAY_COUNT)
                assertEquals(songs, model.uiState.value.topSongs)
                assertEquals(2, queries)
            } finally {
                store.clear()
                Dispatchers.resetMain()
            }
        }

    private fun track(
        id: String,
        plays: Int,
        timeMs: Long,
    ): HistoryStatGroup =
        HistoryStatGroup(
            songId = id,
            title = id,
            artists = "Artist",
            artistNamesJson = null,
            album = null,
            albumId = null,
            thumbnailUrl = null,
            hasSnapshot = false,
            playCount = plays,
            playTimeMs = timeMs,
            lastPlayedAt = 0,
            lastEventId = 0,
            duration = null,
        )
}
