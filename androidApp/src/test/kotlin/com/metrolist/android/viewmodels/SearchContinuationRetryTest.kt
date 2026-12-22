package com.metrolist.android.viewmodels

import com.metrolist.innertubex.InnerTube
import com.metrolist.shared.api.SoundCloudCatalog
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.viewmodels.SearchViewModel
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.setResourceReaderAndroidContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
@OptIn(ExperimentalResourceApi::class)
class SearchContinuationRetryTest {
    @Test
    fun filteredSearchStopsAtAnAlreadyLoadedPageButCanStartFresh() =
        runTest {
            val headers = headersOf(HttpHeaders.ContentType, "application/json")
            val networkBefore = PlaybackNetworkStateStore.current
            Settings.replaceSharedForTest(Settings(MapSettings()))
            Settings.shared.pauseSearchHistory = true
            setResourceReaderAndroidContext(RuntimeEnvironment.getApplication())
            val client =
                HttpClient(
                    MockEngine { request ->
                        val cursor = request.url.parameters["continuation"]
                        val (id, next) =
                            when (cursor) {
                                null -> "one" to "a"
                                "a" -> "two" to "b"
                                "b" -> "three" to "a"
                                else -> error("Unexpected cursor $cursor")
                            }
                        val rows = """[{"musicResponsiveListItemRenderer":{
                            "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$id"}]}}}],
                            "playlistItemData":{"videoId":"$id"}}}]"""
                        val more = """[{"nextContinuationData":{"continuation":"$next"}}]"""
                        val response =
                            if (cursor == null) {
                                """{"contents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{
                                    "title":{"runs":[{"text":"Songs"}]},"contents":$rows,"continuations":$more}}]}}}"""
                            } else {
                                """{"continuationContents":{"musicShelfContinuation":{"contents":$rows,"continuations":$more}}}"""
                            }
                        respond(response, headers = headers)
                    },
                ) { install(ContentNegotiation) { json() } }
            val model = SearchViewModel(backgroundScope, YouTubeRepository(InnerTube(client, retryDelay = {})))
            try {
                PlaybackNetworkStateStore.publish(PlaybackNetworkState("search-cycle-test"))
                model.searchQuery("song")
                model.uiState.first { it.searchSummary != null && !it.isSearching }
                model.searchFiltered(SearchFilter.SONG)
                model.uiState.first { it.filteredResults?.continuation == "a" && !it.isSearching }
                model.loadMoreFilteredResults()
                model.uiState.first { it.filteredResults?.continuation == "b" && !it.isLoadingMore }
                model.loadMoreFilteredResults()
                val finished = model.uiState.first { it.filteredResults?.items?.size == 3 && !it.isLoadingMore }
                assertEquals(listOf("one", "two", "three"), finished.filteredResults?.items?.map { it.id })
                assertNull("Stop at the repeated cursor, not after reading the same page again", finished.filteredResults?.continuation)

                model.searchQuery("another song")
                model.uiState.first {
                    it.query == "another song" && it.selectedFilter == null && !it.isSearching && it.searchSummary != null
                }
                model.searchFiltered(SearchFilter.SONG)
                model.uiState.first { it.filteredResults?.continuation == "a" && !it.isSearching }
                model.loadMoreFilteredResults()
                val second = model.uiState.first { it.filteredResults?.items?.size == 2 && !it.isLoadingMore }
                assertEquals("b", second.filteredResults?.continuation)
            } finally {
                model.close()
                client.close()
                PlaybackNetworkStateStore.publish(networkBefore)
                Settings.replaceSharedForTest(null)
            }
        }

    @Test
    fun youtubeMusicFilterKeepsItsCursorAfterAFailedNextPageAndCanRetry() =
        runTest {
            val network = PlaybackNetworkStateStore.current
            Settings.replaceSharedForTest(Settings(MapSettings()))
            Settings.shared.pauseSearchHistory = true
            setResourceReaderAndroidContext(RuntimeEnvironment.getApplication())
            var failNextPage = true
            val client =
                HttpClient(
                    MockEngine { request ->
                        val isNextPage = request.url.parameters["continuation"] == "cursor"
                        val headers = headersOf(HttpHeaders.ContentType, "application/json")
                        if (isNextPage && failNextPage) {
                            respond("{}", HttpStatusCode.TooManyRequests, headers)
                        } else {
                            val id = if (isNextPage) "two" else "one"
                            val rows = """[{"musicResponsiveListItemRenderer":{
                                "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$id"}]}}}],
                                "playlistItemData":{"videoId":"$id"}}}]"""
                            val body =
                                if (isNextPage) {
                                    """{"continuationContents":{"musicShelfContinuation":{"contents":$rows}}}"""
                                } else {
                                    """{"contents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{
                                    "title":{"runs":[{"text":"Songs"}]},"contents":$rows,
                                    "continuations":[{"nextContinuationData":{"continuation":"cursor"}}]}}]}}}"""
                                }
                            respond(body, headers = headers)
                        }
                    },
                ) { install(ContentNegotiation) { json() } }
            val model =
                SearchViewModel(backgroundScope, YouTubeRepository(InnerTube(client, retryDelay = {}), soundCloud = SoundCloudCatalog))
            try {
                PlaybackNetworkStateStore.publish(PlaybackNetworkState("search-test", connected = false))
                model.searchQuery("query")
                model.uiState.first { it.searchSummary != null && !it.isSearching }
                PlaybackNetworkStateStore.publish(PlaybackNetworkState("search-test"))
                model.searchFiltered(SearchFilter.YOUTUBE_MUSIC)
                model.uiState.first { it.filteredResults?.continuation == "cursor" && !it.isSearching }
                model.loadMoreFilteredResults()
                val failed = model.uiState.first { !it.isLoadingMore && (it.loadMoreFailed || it.filteredResults?.continuation == null) }
                assertEquals("cursor", failed.filteredResults?.continuation)
                assertEquals(listOf("one"), failed.filteredResults?.items?.map { it.id })
                assertTrue(failed.loadMoreFailed)

                failNextPage = false
                model.retryLoadMoreFilteredResults()
                val retried = model.uiState.first { it.filteredResults?.items?.size == 2 && !it.isLoadingMore }
                assertEquals(listOf("one", "two"), retried.filteredResults?.items?.map { it.id })
                assertNull(retried.filteredResults?.continuation)
            } finally {
                model.close()
                client.close()
                PlaybackNetworkStateStore.publish(network)
                Settings.replaceSharedForTest(null)
            }
        }
}
