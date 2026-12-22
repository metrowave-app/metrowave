package com.metrolist.shared.api

import com.metrolist.innertubex.extraction.AudioQuality
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IosSoundCloudTest {
    @Test
    fun nativeCatalogIsEnabled() {
        assertSame(SoundCloudCatalog, createSoundCloudCatalog())
    }

    @Test
    fun refreshesExpiredPublicClientAndPreservesEncodedQuery() =
        runTest {
            val old = "a".repeat(32)
            val fresh = "b".repeat(32)
            var homepageReads = 0
            val clients = mutableListOf<String>()
            val engine =
                MockEngine { request ->
                    when (request.url.host) {
                        "soundcloud.com" -> {
                            homepageReads++
                            respond("""<script src="https://a-v2.sndcdn.com/assets/app.js"></script>""")
                        }

                        "a-v2.sndcdn.com" -> {
                            respond("""{client_id:"${if (homepageReads == 1) old else fresh}"}""")
                        }

                        "api-v2.soundcloud.com" -> {
                            assertEquals("rock & roll", request.url.parameters["q"])
                            val id = requireNotNull(request.url.parameters["client_id"])
                            clients += id
                            if (id == old) respond("{}", HttpStatusCode.Unauthorized) else respond("""{"collection":[]}""")
                        }

                        else -> {
                            error("Unexpected request to ${request.url.host}")
                        }
                    }
                }
            val http = HttpClient(engine)
            try {
                val api = SoundCloudWebClient(http)
                repeat(2) { api.get("$SOUNDCLOUD_API/search?client_id=stale", "q" to "rock & roll") }
                assertEquals(listOf(old, fresh, fresh), clients)
                assertEquals(2, homepageReads)
                assertFailsWith<IllegalArgumentException> { api.get("https://example.org/search") }
            } finally {
                http.close()
            }
        }

    @Test
    fun selectsFullLengthFormatsSupportedByAVPlayer() {
        fun row(
            preset: String,
            protocol: String,
            mime: String,
            snipped: Boolean = false,
        ) = """{"preset":"$preset","url":"$SOUNDCLOUD_API/media/test","snipped":$snipped,
                "format":{"protocol":"$protocol","mime_type":"$mime"}}"""
        val rows =
            listOf(
                row("mp3_128k", "progressive", "audio/mpeg"),
                row("aac_256k", "hls", "audio/mp4"),
                row("opus_64k", "progressive", "audio/ogg"),
                row("preview", "progressive", "audio/mpeg", true),
            )

        fun formats(
            policy: String,
            hls: Boolean,
            excluded: Set<String> = emptySet(),
        ): List<String> {
            val data =
                Json
                    .parseToJsonElement(
                        """{"streamable":true,"policy":"$policy","media":{"transcodings":[${rows.joinToString(",")}]}}""",
                    ).jsonObject
            return iosSoundCloudFormats(data, AudioQuality.HIGH, hls, excluded).map { it.profile }
        }
        assertEquals(listOf("mp3_128k/progressive"), formats("ALLOW", false))
        assertEquals(listOf("aac_256k/hls", "mp3_128k/progressive"), formats("MONETIZE", true))
        assertEquals(listOf("mp3_128k/progressive"), formats("ALLOW", true, setOf("aac_256k")))
        assertTrue(formats("BLOCK", true).isEmpty())
    }
}
