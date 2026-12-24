package com.metrolist.shared.storage

import com.metrolist.shared.youtube.playback.PlaybackResource
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class SoundCloudStreamDownloadTest {
    private val manifestUrl = "https://playback.media-streaming.soundcloud.cloud/song/playlist.m3u8?token=1"

    private fun resource(url: String) =
        PlaybackResource(
            "sc-track-id",
            url,
            emptyMap(),
            null,
            null,
            mimeType = if (".m3u8" in url) "application/x-mpegURL" else "audio/mpeg",
            clientName = "SoundCloud",
            profileId = "aac_160k/hls",
            requireBoundedRange = false,
        )

    @Test
    fun segmentsAreJoinedInOrderBehindTheirHeader() =
        runTest {
            val manifest = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:9,\na.m4s\n#EXTINF:9,\nb.m4s\n#EXT-X-ENDLIST\n"
            val files =
                mapOf(
                    "/song/playlist.m3u8" to manifest.encodeToByteArray(),
                    "/song/init.mp4" to ByteArray(20_000) { 1 },
                    "/song/a.m4s" to ByteArray(20_000) { 2 },
                    "/song/b.m4s" to ByteArray(20_000) { 3 },
                )
            val client = HttpClient(MockEngine { respond(files.getValue(it.url.encodedPath)) })
            var saved = ByteArray(0)

            val (mimeType, size) =
                downloadSoundCloudStream(client, resource(manifestUrl), 1_000_000L) { bytes, count -> saved += bytes.copyOf(count) }

            assertEquals("audio/mp4", mimeType)
            assertEquals(60_000L, size)
            assertContentEquals(ByteArray(20_000) { 1 } + ByteArray(20_000) { 2 } + ByteArray(20_000) { 3 }, saved)
        }

    @Test
    fun signedSegmentAddressesDoNotInheritThePlaylistQuery() {
        val segment = "https://cf-hls-media.sndcdn.com/media/a.mp3?Policy=segment&Signature=a~b_"
        val manifest = "#EXTM3U\n#EXTINF:9,\n$segment\n#EXTINF:9,\nb.mp3\n#EXT-X-ENDLIST\n"

        assertEquals(
            listOf(segment, "https://playback.media-streaming.soundcloud.cloud/song/b.mp3"),
            soundCloudPlaylistParts(manifestUrl, manifest),
        )
    }

    @Test
    fun encryptedPartialAndForeignPlaylistsAreRefused() {
        fun parts(body: String) = soundCloudPlaylistParts(manifestUrl, "#EXTM3U\n$body")
        assertFailsWith<IllegalArgumentException> { parts("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\na.m4s\n#EXT-X-ENDLIST") }
        assertFailsWith<IllegalArgumentException> { parts("a.m4s") }
        assertFailsWith<IllegalArgumentException> { parts("https://example.org/a.m4s\n#EXT-X-ENDLIST") }
        assertEquals(1, parts("#EXT-X-KEY:METHOD=NONE\na.m4s\n#EXT-X-ENDLIST").size)
        assertFalse(isSoundCloudMediaUrl("https://sndcdn.com.example.org/a"))
        assertFalse(isSoundCloudMediaUrl("http://cf-media.sndcdn.com/a"))
    }
}
