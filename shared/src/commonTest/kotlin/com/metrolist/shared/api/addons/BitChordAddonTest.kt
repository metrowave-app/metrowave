package com.metrolist.shared.api.addons

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BitChordAddonTest {
    private val manifest =
        """
        {"id":"music","name":"Test Music","resources":["search","stream"],
         "settings":[{"key":"quality","default":"standard","options":[{"value":"standard"},{"value":"flac","label":"FLAC"}]},
                     {"key":"mix","default":"stereo"}]}
        """.trimIndent()
    private val track = """{"id":"1/2?:ż","title":"Blue Moon","artist":"Nova","duration":201,"artworkURL":"https://art.test/cover.jpg"}"""
    private val source = SongItem("sc-track-original", "Blue Moon", null, listOf(ArtistTiny(null, "Nova")), null, duration = 200)
    private val stream = """{"url":"https://media.test/play","mimeType":"audio/flac","sampleRate":44.1,"bitrate":800}"""

    private fun client(handler: (Url) -> Pair<Int, String>) =
        BitChordClient(
            HttpClient(
                MockEngine { request ->
                    val (status, body) = handler(request.url)
                    respond(body, status = HttpStatusCode.fromValue(status))
                },
            ),
        )

    private suspend fun BitChordClient.play(
        addons: List<InstalledAddon>,
        song: SongItem,
        download: Boolean = false,
        output: Boolean = false,
        excluded: Set<String> = emptySet(),
    ) = resolve(addons, song.id, song, "HIGH", download, true, excluded, output)

    @Test
    fun directResultPreservesRemoteIdQualityAndMetadata() =
        runBlocking {
            val requests = mutableListOf<Url>()
            val client =
                client { url ->
                    requests += url
                    200 to
                        when {
                            url.encodedPath.endsWith("manifest.json") -> manifest
                            url.encodedPath.endsWith("/search") -> """{"tracks":[$track]}"""
                            else -> stream
                        }
                }
            val addon = client.inspect("https://addons.test/personal/manifest.json").copy(quality = "flac")
            val page = client.search(listOf(addon), "Blue Moon & Nova")
            val song = page.items.single() as SongItem
            assertEquals(201L, song.duration)
            assertEquals("Nova", song.artists.single().name)
            assertEquals("https://art.test/cover.jpg", song.thumbnail)
            assertEquals("Blue Moon & Nova", requests[1].parameters["q"])
            val resource = client.play(listOf(addon), song)!!
            assertEquals("audio/flac", resource.mimeType)
            assertEquals(44_100, resource.sampleRate)
            assertEquals(800_000, resource.bitrate)
            assertEquals("https://media.test/play", resource.url)
            assertEquals(listOf("personal", "stream", "1/2?:ż"), requests.last().segments.filter(String::isNotEmpty))
            assertTrue(requests.last().encodedPath.contains("%2F", ignoreCase = true))
            assertEquals("stereo", requests.last().parameters["mix"])
            assertEquals("flac", requests.last().parameters["quality"])
            assertEquals(3, requests.size)
        }

    @Test
    fun matchedTracksRespectPriorityDisabledSourcesAndFallback() =
        runBlocking {
            val requests = mutableListOf<Url>()
            val client =
                client { url ->
                    requests += url
                    200 to
                        when {
                            url.encodedPath.endsWith("manifest.json") -> manifest

                            url.encodedPath.endsWith(
                                "search",
                            ) && url.host == "wrong.test" -> """{"tracks":[${track.replace(
                                "Nova",
                                "Another artist",
                            )},${track.replace("201", "320")}]}"""

                            url.encodedPath.endsWith("search") -> """{"tracks":[$track]}"""

                            else -> stream
                        }
                }
            val wrong = client.inspect("https://wrong.test")
            val good = client.inspect("https://good.test")
            val second = client.inspect("https://second.test")
            requests.clear()
            assertEquals(good.profile, client.play(listOf(wrong, second.copy(enabled = false), good), source)?.profileId)
            assertEquals(listOf("wrong.test", "good.test", "good.test"), requests.map { it.host })
            assertEquals("Nova", requests.first().parameters["artist"])
            assertEquals(second.profile, client.play(listOf(second, good), source)?.profileId)
            assertEquals(good.profile, client.play(listOf(second, good), source, excluded = setOf(second.profile))?.profileId)
            assertNull(client.play(listOf(wrong), source))
            assertNull(client.play(emptyList(), source))
        }

    @Test
    fun enforcesOfficialAppDownloadAndOutputRequirements() =
        runBlocking {
            val requests = mutableListOf<Url>()
            val client =
                client { url ->
                    requests += url
                    val body =
                        when {
                            url.host == "locked.test" -> """{"id":"locked","bitchordAuth":"1"}"""
                            url.encodedPath.endsWith("manifest.json") -> """{"id":"gated","allowDownloads":0,"checkValidLossless":true}"""
                            else -> stream
                        }
                    200 to body
                }
            assertEquals(AddonIssue.AUTH, assertFailsWith<AddonException> { client.inspect("https://locked.test") }.issue)
            val addon = client.inspect("https://open.test")
            val direct = source.copy(id = "${addon.profile}.dG9rZW4")
            assertNull(client.play(listOf(addon), direct, output = false))
            assertNull(client.play(listOf(addon), direct, download = true, output = true))
            assertNull(client.play(listOf(addon.copy(enabled = false)), direct, output = true))
            assertEquals(2, requests.size)
            val played = client.play(listOf(addon), direct, output = true)!!
            assertEquals(addon.profile, played.profileId)
            assertFalse(played.canStoreOffline)
        }

    @Test
    fun searchOnlyAndLegacyEndpointsCanPlayAfterRestart() =
        runBlocking {
            val inline = track.dropLast(1) + ""","streamURL":"https://media.test/live.m3u8"}"""
            val client =
                client { url ->
                    when {
                        url.host == "old.test" && url.encodedPath.endsWith("manifest.json") -> 404 to ""
                        url.encodedPath.endsWith("manifest.json") -> 200 to """{"id":"inline","resources":["search"]}"""
                        url.encodedPath.endsWith("search") -> 200 to """{"tracks":[$inline]}"""
                        else -> 404 to ""
                    }
                }
            for (host in listOf("inline", "old")) {
                val addon = client.inspect("https://$host.test/")
                val song = client.search(listOf(addon), "Blue Moon").items.single() as SongItem
                assertEquals("application/x-mpegURL", client.play(listOf(addon), song)?.mimeType)
                assertNull(client.play(listOf(addon), song, download = true))
            }
        }

    @Test
    fun failedProvidersDoNotHideHealthyResultsOrGrantAccess() =
        runBlocking {
            val client =
                client { url ->
                    when {
                        url.encodedPath.endsWith("manifest.json") -> 200 to manifest
                        url.host == "open.test" && url.encodedPath.endsWith("search") -> 200 to """{"tracks":[$track]}"""
                        else -> 403 to "{}"
                    }
                }
            val open = client.inspect("https://open.test")
            val failed = client.inspect("https://failed.test")
            val page = client.search(listOf(failed, open), "Blue Moon")
            assertEquals(1, page.items.size)
            assertFalse(page.onlineSearchFailed)
            assertTrue(client.search(listOf(failed), "Blue Moon").onlineSearchFailed)
            assertNull(client.play(listOf(open), page.items.single() as SongItem))
        }

    @Test
    fun rechecksAnExpiredManifestAndKeepsLibraryIdsAfterReinstall() =
        runBlocking {
            var time = 1_000L
            var restricted = false
            var searches = 0
            val http =
                HttpClient(
                    MockEngine { request ->
                        val body =
                            if (request.url.encodedPath.endsWith("manifest.json")) {
                                if (restricted) """{"id":"changed","bitchordAuth":true}""" else manifest
                            } else {
                                searches++
                                """{"tracks":[$track]}"""
                            }
                        respond(body)
                    },
                )
            val client = BitChordClient(http) { time }
            val addon = client.inspect("https://example.test/music")
            val second = client.inspect("https://example.test/music/manifest.json")
            assertEquals(addon.key, second.key)
            assertEquals(1, client.search(listOf(addon), "Blue Moon").items.size)
            time += 901_000
            restricted = true
            assertTrue(client.search(listOf(second), "Blue Moon").onlineSearchFailed)
            assertEquals(1, searches)
        }
}
