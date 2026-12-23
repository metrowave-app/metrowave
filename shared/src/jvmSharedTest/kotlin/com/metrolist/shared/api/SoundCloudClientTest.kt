package com.metrolist.shared.api

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.metrolist.shared.ui.player.playbackPixelIntervalMs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoundCloudClientTest {
    @Test
    fun concurrentRequestsShareMetadataAndCanLoadOtherTracks() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache = SoundCloudPageCache<String, String>(2, 100) { 0L }
            val first =
                async {
                    cache.get("track") {
                        started.complete(Unit)
                        release.await()
                        "original"
                    }
                }
            started.await()
            val duplicate = async { cache.get("track") { error("duplicate load") } }
            assertEquals("second", cache.get("other") { "second" })
            release.complete(Unit)
            assertEquals(first.await(), duplicate.await())
        }

    @Test
    fun expirationRefreshEvictionAndFailurePermitReload() =
        runTest {
            var time = 0L
            var counter = 0
            val cache = SoundCloudPageCache<String, Int>(2, 100) { time }

            suspend fun get(
                key: String,
                refresh: Boolean = false,
            ) = cache.get(key, refresh) { ++counter }
            assertEquals(1, get("a"))
            assertEquals(2, get("b"))
            time = 99
            assertEquals(1, get("a"))
            assertEquals(3, get("c"))
            assertEquals(4, get("b"))
            assertEquals(5, get("b", refresh = true))
            time = 199
            assertEquals(6, get("b"))
            assertFailsWith<IOException> { cache.get("b", refresh = true) { throw IOException("offline") } }
            assertEquals(7, get("b"))
        }

    @Test
    fun shareLinksRoundTripAndRejectUnknownHostsAndTimestamps() {
        val track =
            assertIs<YouTubeUrlParser.ParsedUrl.Video>(parseSoundCloudLink("https://m.soundcloud.com/Artist/Track/?si=abc#t=1:02:03"))
        assertEquals("https://soundcloud.com/artist/track", soundCloudUrl(track.id, SoundCloudKind.TRACK))
        assertIs<YouTubeUrlParser.ParsedUrl.Artist>(parseSoundCloudLink("https://soundcloud.com/artist"))
        assertIs<YouTubeUrlParser.ParsedUrl.Playlist>(parseSoundCloudLink("https://soundcloud.com/artist/sets/list"))
        assertTrue(isSoundCloudShortLink("https://on.soundcloud.com/aB123?si=x"))
        assertNull(parseSoundCloudLink("https://soundcloud.com.example/a/b"))
        assertNull(parseSoundCloudLink("https://soundcloud.com/a/likes"))
        assertEquals(3_723_000L, soundCloudStartPositionMs("#t=1:02:03"))
        assertEquals(3_723_000L, soundCloudStartPositionMs("#t=" + soundCloudTimestamp(3723)))
        listOf("#t=1:60", "#t=-2", "#t=9223372036854775807:59").forEach { assertEquals(0L, soundCloudStartPositionMs(it)) }
    }

    @Test
    fun formatsRespectStreamabilityQualityTransportAndRetry() {
        fun format(
            preset: String,
            proto: String,
            clipped: Boolean = false,
            host: String = "api-v2.soundcloud.com",
        ) =
            """{"preset":"$preset","url":"https://$host/media/$preset","snipped":$clipped,"format":{"protocol":"$proto","mime_type":"audio/mp4"}}"""
        val rows =
            listOf(
                format("aac_160k", "hls"),
                format("aac_96k", "hls"),
                format("aac_64k", "progressive"),
                format("drm", "encrypted-hls"),
                format("preview", "hls", true),
                format("foreign", "hls", host = "sample.org"),
            )

        fun page(
            policy: String,
            streamable: Boolean = true,
        ) = Json
            .parseToJsonElement(
                """{"policy":"$policy","streamable":$streamable,"media":{"transcodings":[${rows.joinToString(",")}]}}""",
            ).jsonObject
        assertEquals(listOf(160, 96, 64), soundCloudFormats(page("ALLOW"), AudioQuality.AUTO, true, emptySet()).map { it.kbps })
        assertEquals(listOf(64, 96, 160), soundCloudFormats(page("ALLOW"), AudioQuality.LOW, true, emptySet()).map { it.kbps })
        assertEquals(listOf(64), soundCloudFormats(page("ALLOW"), AudioQuality.AUTO, false, emptySet()).map { it.kbps })
        assertEquals(96, soundCloudFormats(page("MONETIZE"), AudioQuality.AUTO, true, setOf("aac_160k/hls")).first().kbps)
        assertTrue(soundCloudFormats(page("BLOCK"), AudioQuality.AUTO, true, emptySet()).isEmpty())
        assertTrue(soundCloudFormats(page("ALLOW", false), AudioQuality.AUTO, true, emptySet()).isEmpty())
    }

    @Test
    fun previewTracksKeepTheirFullLength() {
        val previews = SoundCloudPreviewDurations(capacity = 2)

        fun track(
            name: String,
            policy: String,
        ) =
            """{"track":{"permalink_url":"https://soundcloud.com/artist/$name","policy":"$policy","duration":30000,"full_duration":215000}}"""
        previews.remember("not json \"SNIP\"")
        previews.remember("""{"collection":[${track("one", "SNIP")},${track("full", "ALLOW")}]}""")

        fun id(name: String) = requireNotNull(soundCloudId(SoundCloudKind.TRACK, "https://soundcloud.com/artist/$name"))
        assertEquals(215L, previews[id("one")])
        assertNull(previews[id("full")])
        previews.remember("[${track("two", "SNIP")},${track("three", "SNIP")}]")
        assertNull(previews[id("one")])
        assertEquals(215L, previews[id("three")])
    }

    @Test
    fun positionSamplingFollowsPixelWidthAndSpeed() {
        assertEquals(250L, playbackPixelIntervalMs(180_000, 720, 1f))
        assertEquals(125L, playbackPixelIntervalMs(180_000, 720, 2f))
        assertEquals(16L, playbackPixelIntervalMs(1_000, 720, 1f))
        assertEquals(1_000L, playbackPixelIntervalMs(7_200_000, 720, 1f))
        assertNull(playbackPixelIntervalMs(180_000, 0, 1f))
        assertNull(playbackPixelIntervalMs(180_000, 720, Float.NaN))
    }
}
