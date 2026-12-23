package com.metrolist.shared.api.qobuz

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QobuzClientTest {
    private val song = SongItem("sc-track-original", "Blue Moon", null, listOf(ArtistTiny(null, "Nova")), null, duration = 200)
    private val options = QobuzOptions(QobuzBackend.MONOKENNY, 6, "PL")
    private val row = """{"id":"123","title":"Blue Moon","performer":{"name":"Nova"},"duration":201}"""
    private val search = """{"success":true,"data":{"tracks":{"items":[$row]}}}"""
    private val stream = """{"success":true,"data":{"url":"https://media.test/audio.flac","sampling_rate":44.1}}"""
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private fun flac(seconds: Int = 200): ByteArray {
        val bytes = ByteArray(42)
        "fLaC".encodeToByteArray().copyInto(bytes)
        bytes[7] = 34
        val packed = (44_100L shl 44) or (1L shl 41) or (15L shl 36) or (44_100L * seconds)
        for (index in 0..7) bytes[18 + index] = (packed ushr (56 - index * 8)).toByte()
        return bytes
    }

    @Test
    fun matchingRejectsDifferentRecordingsAndMissingDuration() {
        assertTrue(QobuzClient.sameRecording(song, json(row)))
        assertFalse(QobuzClient.sameRecording(song, json(row.replace("Blue Moon", "Blue Moon Live"))))
        assertFalse(QobuzClient.sameRecording(song, json(row.replace("Nova", "Cover Artist"))))
        assertFalse(QobuzClient.sameRecording(song, json(row.replace("201", "230"))))
        assertFalse(QobuzClient.sameRecording(song.copy(duration = null), json(row)))
    }

    @Test
    fun flacProbeRejectsPreviewAndNonFlac() {
        assertEquals(44_100, QobuzClient.flacSampleRate(flac(), 200))
        assertNull(QobuzClient.flacSampleRate(flac(30), 200))
        assertNull(QobuzClient.flacSampleRate(ByteArray(42), 200))
        assertNull(QobuzClient.flacSampleRate(flac().copyOf(20), 200))
    }

    @Test
    fun streamValidationRejectsPreviewLossyAndUnsafeUrls() {
        val data = json(stream)["data"]!!.jsonObject
        fun resolve(text: String) = QobuzClient.streamResource(song, options.backend, json("{}"), json(text), 100_000)
        assertEquals("audio/flac", QobuzClient.streamResource(song, options.backend, json(stream), data, 100_000)?.mimeType)
        assertNull(resolve("""{"url":"http://media.test/a.flac"}"""))
        assertNull(resolve("""{"url":"https://secret@media.test/a.flac"}"""))
        assertNull(resolve("""{"url":"https://media.test/a.mp3"}"""))
        assertNull(resolve("""{"url":"https://media.test/a","mime_type":"audio/mpeg"}"""))
        assertNull(resolve("""{"url":"https://media.test/a.flac","previewDetected":true}"""))
        assertNull(resolve("""{"url":"https://media.test/a.flac?etsp=50"}"""))
    }

    @Test
    fun resolveFallsBackAndPreservesQueueIdentityAndVerifiedQuality() = runBlocking {
        val hosts = mutableListOf<String>()
        val http = HttpClient(MockEngine { request ->
            hosts += request.url.host
            when (request.url.host) {
                "qobuz.kennyy.com.br" -> respond("blocked", HttpStatusCode.Forbidden)
                "media.test" -> {
                    assertEquals("bytes=0-41", request.headers["Range"])
                    respond(flac(), HttpStatusCode.PartialContent)
                }
                else -> {
                    assertEquals("PL", request.headers["Token-Country"])
                    respond(if (request.url.encodedPath.endsWith("get-music")) search else stream)
                }
            }
        })
        try {
            val client = QobuzClient(http)
            val result = client.resolve(song, options, emptySet())!!
            assertEquals(song.id, result.videoId)
            assertEquals("qobuz-squid", result.profileId)
            assertEquals(44_100, result.sampleRate)
            assertFalse(result.canStoreOffline)
            hosts.clear()
            assertNull(client.resolve(song, options, setOf("qobuz-squid")))
            assertTrue(hosts.isEmpty()) // Monokenny remains in cooldown, Jumo has no PL catalog.
        } finally {
            http.close()
        }
    }

    @Test
    fun cancellationIsNotConvertedToFallback() = runBlocking {
        val http = HttpClient(MockEngine { throw CancellationException("cancelled") })
        try {
            assertFailsWith<CancellationException> { QobuzClient(http).resolve(song, options, emptySet()) }
        } finally {
            http.close()
        }
    }

    @Test
    fun nonMusicAndInvalidConfigurationDoNotMakeRequests() = runBlocking {
        val http = HttpClient(MockEngine { error("Unexpected request") })
        try {
            val client = QobuzClient(http)
            assertNull(client.resolve(song.copy(isLocal = true), options, emptySet()))
            assertNull(client.resolve(song.copy(isUploaded = true), options, emptySet()))
            assertNull(client.resolve(song, options.copy(quality = 5), emptySet()))
            assertNull(client.resolve(song, options.copy(country = ""), emptySet()))
        } finally {
            http.close()
        }
    }
}
