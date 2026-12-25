package com.metrolist.shared.recognition

import com.metrolist.shared.network.ExpectedHttpFailureStatusCodes
import com.metrolist.shared.network.createHttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The same Shazam request Android sends, for the iOS recognizer. */
internal object IosShazamClient {
    private val client by lazy { createHttpClient() }

    /** Returns null when Shazam has no match. */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun recognize(
        signature: String,
        sampleDurationMs: Long,
    ): RecognitionResult? {
        val timestamp = Clock.System.now().epochSeconds
        val body =
            buildJsonObject {
                put(
                    "geolocation",
                    buildJsonObject {
                        put("altitude", Random.nextDouble(100.0, 500.0))
                        put("latitude", Random.nextDouble(-90.0, 90.0))
                        put("longitude", Random.nextDouble(-180.0, 180.0))
                    },
                )
                put(
                    "signature",
                    buildJsonObject {
                        put("samplems", sampleDurationMs)
                        put("timestamp", timestamp)
                        put("uri", signature)
                    },
                )
                put("timestamp", timestamp)
                put("timezone", "Europe/London")
            }.toString()
        val url =
            "https://amp.shazam.com/discovery/v5/en/US/android/-/tag/${Uuid.random().toString().uppercase()}/${Uuid.random()}" +
                "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"
        val response =
            client.post(url) {
                attributes.put(ExpectedHttpFailureStatusCodes, setOf(404))
                header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Build/UQ1A)")
                header("Content-Language", "en_US")
                contentType(ContentType.Application.Json)
                setBody(body)
                timeout { requestTimeoutMillis = 35_000 }
            }
        val status = response.status.value
        if (status == 404) return null
        if (status !in 200..299) throw ShazamHttpException(status)
        return parse(response.bodyAsText())
    }

    private fun parse(text: String): RecognitionResult? {
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
        val track = root["track"] as? JsonObject ?: return null
        val metadata =
            track["sections"]
                .objects()
                .firstOrNull { it.string("type") == "SONG" }
                ?.get("metadata")
                .objects()
                .mapNotNull { item -> item.string("title")?.let { it to item.string("text") } }
                .toMap()
        val images = track["images"] as? JsonObject
        return RecognitionResult(
            trackId = track.string("key") ?: root.string("tagid").orEmpty(),
            title = track.string("title").orEmpty(),
            artist = track.string("subtitle").orEmpty(),
            album = metadata["Album"],
            coverArtUrl = images?.string("coverart"),
            coverArtHqUrl = images?.string("coverarthq"),
            genre = (track["genres"] as? JsonObject)?.string("primary"),
            releaseDate = metadata["Released"],
            label = metadata["Label"],
            shazamUrl = track.string("url"),
            isrc = track.string("isrc"),
        ).takeIf { it.title.isNotBlank() }
    }

    private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
}

internal class ShazamHttpException(
    val status: Int,
) : IllegalStateException("Shazam request failed with HTTP $status")
