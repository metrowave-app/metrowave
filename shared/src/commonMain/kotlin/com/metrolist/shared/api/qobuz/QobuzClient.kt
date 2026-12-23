/*
 * MetroWave (C) 2026, GPL-3.0.
 * Resolver protocols adapted from Meld's QobuzAudioProvider (Metrolist Project, GPL-3.0),
 * ufoptg/Meld, commit 9fda18c06ca99fbd3f8a8b7823e6f54d7275ad6a.
 */
package com.metrolist.shared.api.qobuz

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLive
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.network.readTextLimited
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.utils.systemCountryCode
import com.metrolist.shared.youtube.logging.YtLogger
import com.metrolist.shared.youtube.playback.PlaybackResource
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal enum class QobuzBackend(
    val base: String,
) {
    MONOKENNY("https://qobuz.kennyy.com.br"),
    JUMO("https://jumo-dl.pages.dev"),
    SQUID("https://qobuz.squid.wtf"),
}

internal data class QobuzOptions(
    val backend: QobuzBackend,
    val quality: Int,
    val country: String,
) {
    companion object {
        fun current(): QobuzOptions? {
            val settings = Settings.shared
            if (!settings.qobuzEnabled) return null
            val backend = QobuzBackend.entries.firstOrNull { it.name == settings.qobuzBackend } ?: return null
            val country = settings.contentCountry.takeUnless { it == "SYSTEM" } ?: systemCountryCode()
            if (!Regex("[A-Za-z]{2}").matches(country)) return null
            return QobuzOptions(backend, settings.qobuzQuality, country.uppercase()).takeIf { it.quality in listOf(6, 27) }
        }
    }
}

internal object QobuzPlayback {
    val client by lazy { QobuzClient(createHttpClient()) }
}

internal class QobuzClient(
    private val http: HttpClient,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()
    private val cooldowns = mutableMapOf<QobuzBackend, Long>()
    private val matches = linkedMapOf<Pair<String, SongItem>, String>()

    suspend fun resolve(
        song: SongItem,
        options: QobuzOptions,
        excluded: Set<String>,
    ): PlaybackResource? {
        if (song.isLocal || song.isUploaded || song.isLive || song.isPodcast || song.title.isBlank() || song.artists.isEmpty()) return null
        if (options.quality !in listOf(6, 27) || !Regex("[A-Z]{2}").matches(options.country)) return null
        val order = listOf(options.backend) + QobuzBackend.entries.filter { it != options.backend }
        return withTimeoutOrNull(7_500L) {
            for (backend in order) {
                if (backend.profile in excluded) continue
                if (backend == QobuzBackend.JUMO && options.country !in setOf("FR", "NL", "NZ", "JP")) continue
                if (mutex.withLock { (cooldowns[backend] ?: 0L) > nowMs() }) continue
                val resource =
                    try {
                        withTimeoutOrNull(2_400L) { resolveBackend(song, options, backend) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        YtLogger.d("Qobuz", "Resolver failed backend=${backend.name}")
                        null
                    }
                if (resource != null) return@withTimeoutOrNull resource
            }
            null
        }
    }

    private suspend fun request(
        backend: QobuzBackend,
        path: String,
        params: Map<String, String>,
        country: String,
    ): JsonObject {
        val url =
            URLBuilder(backend.base + path)
                .apply {
                    params.forEach { (key, value) -> parameters.append(key, value) }
                }.build()
        val response =
            http
                .prepareGet(url) {
                    header("Accept", "application/json")
                    header("Origin", backend.base)
                    header("Referer", "${backend.base}/")
                    if (backend == QobuzBackend.SQUID) header("Token-Country", country)
                }.readTextLimited(2_097_152)
        if (response.status.value in listOf(403, 429)) {
            mutex.withLock { cooldowns[backend] = nowMs() + 300_000L }
        }
        check(response.status.value in 200..299) { "Qobuz HTTP ${response.status.value}" }
        val root = Json.parseToJsonElement(response.body ?: error("Qobuz response exceeded limit")) as JsonObject
        if (root.text("error")?.contains("captcha", true) == true) {
            mutex.withLock { cooldowns[backend] = nowMs() + 300_000L }
        }
        check(root.text("error") == null && root.text("success") != "false") { "Qobuz resolver rejected request" }
        return root
    }

    private suspend fun resolveBackend(
        song: SongItem,
        options: QobuzOptions,
        backend: QobuzBackend,
    ): PlaybackResource? {
        // Jumo has no reliable search endpoint; Meld searches another backend for it.
        val searchBackend = if (backend == QobuzBackend.JUMO) QobuzBackend.MONOKENNY else backend
        val cacheKey = options.country to song
        val cached = mutex.withLock { matches[cacheKey] }
        val track =
            cached ?: run {
                val root =
                    request(
                        searchBackend,
                        "/api/get-music",
                        mapOf("q" to "${song.title} ${song.artists.first().name}", "offset" to "0"),
                        options.country,
                    )
                val rows = ((root["data"] as? JsonObject)?.get("tracks") as? JsonObject)?.get("items") as? JsonArray
                rows
                    .orEmpty()
                    .filterIsInstance<JsonObject>()
                    .firstOrNull { sameRecording(song, it) }
                    ?.text("id") ?: return null
            }
        val qualities = if (options.quality == 27) listOf(27, 7, 6) else listOf(6)
        for (quality in qualities) {
            if (mutex.withLock { (cooldowns[backend] ?: 0L) > nowMs() }) break
            val resource =
                try {
                    val jumo = backend == QobuzBackend.JUMO
                    val params =
                        if (jumo) {
                            mapOf("track_id" to track, "format_id" to quality.toString(), "region" to options.country)
                        } else {
                            mapOf("track_id" to track, "quality" to quality.toString())
                        }
                    val root = request(backend, if (jumo) "/fetch" else "/api/download-music", params, options.country)
                    val data = if (jumo) root else root["data"] as? JsonObject ?: continue
                    val candidate = streamResource(song, backend, root, data, nowMs()) ?: continue
                    val verifiedRate = verifyFlac(candidate.url, song.duration) ?: continue
                    candidate.copy(sampleRate = verifiedRate)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    YtLogger.d("Qobuz", "Quality failed backend=${backend.name} quality=$quality")
                    continue
                }
            mutex.withLock {
                matches.remove(cacheKey)
                matches[cacheKey] = track
                if (matches.size > 128) matches.remove(matches.keys.first())
            }
            return resource
        }
        if (cached != null) mutex.withLock { matches.remove(cacheKey) }
        return null
    }

    private suspend fun verifyFlac(
        url: String,
        expectedDuration: Long?,
    ): Int? =
        http.prepareGet(url) { header("Range", "bytes=0-41") }.execute { response ->
            if (response.status.value !in listOf(200, 206)) return@execute null
            val channel = response.bodyAsChannel()
            val bytes = ByteArray(42)
            try {
                var offset = 0
                while (offset < bytes.size) {
                    val count = channel.readAvailable(bytes, offset, bytes.size - offset)
                    if (count < 0) return@execute null
                    offset += count
                }
                flacSampleRate(bytes, expectedDuration)
            } finally {
                channel.cancel(null)
            }
        }

    internal companion object {
        fun flacSampleRate(
            bytes: ByteArray,
            expectedDuration: Long?,
        ): Int? {
            if (bytes.size < 42 || bytes.copyOfRange(0, 4).decodeToString() != "fLaC") return null
            if ((bytes[4].toInt() and 0x7f) != 0 || bytes[5] != 0.toByte() || bytes[6] != 0.toByte() || bytes[7] != 34.toByte()) return null
            var packed = 0L
            for (index in 18..25) packed = (packed shl 8) or (bytes[index].toLong() and 255)
            val rate = ((packed ushr 44) and 0xfffff).toInt()
            val samples = packed and 0xfffffffffL
            if (rate !in 8_000..384_000 || samples == 0L) return null
            if (expectedDuration != null && abs(samples.toDouble() / rate - expectedDuration) > 5) return null
            return rate
        }

        fun sameRecording(
            source: SongItem,
            row: JsonObject,
        ): Boolean {
            fun normalized(value: String) = value.lowercase().filter(Char::isLetterOrDigit)
            // Keep version descriptors: a remix/live/remaster must never silently replace the recording.
            val title = listOfNotNull(row.text("title"), row.text("version")).joinToString(" ")
            if (normalized(source.title) != normalized(title)) return false
            val performer = (row["performer"] as? JsonObject)?.text("name") ?: return false
            if (source.artists.none { normalized(it.name) == normalized(performer) }) return false
            val duration = row.text("duration")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return false
            val originalDuration = source.duration?.takeIf { it > 0 } ?: return false
            return abs(originalDuration - duration) <= 5
        }

        fun streamResource(
            source: SongItem,
            backend: QobuzBackend,
            root: JsonObject,
            data: JsonObject,
            now: Long,
        ): PlaybackResource? {
            if (root.preview() || data.preview()) return null
            val raw = data.text("directUrl") ?: data.text("url") ?: return null
            val url =
                runCatching { Url(raw) }.getOrNull()?.takeIf {
                    it.protocol == URLProtocol.HTTPS && it.host.isNotBlank() && it.user == null && it.password == null
                } ?: return null
            if (url.encodedPath.contains("preview", true) || url.encodedPath.endsWith(".mp3", true)) return null
            val mime = data.text("mime_type") ?: data.text("mimeType")
            if (mime != null && mime.substringBefore(';').lowercase() !in setOf("audio/flac", "audio/x-flac")) return null
            val sampleRate =
                data.text("sampling_rate")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.let {
                    (if (it < 1_000) it * 1_000 else it).takeIf { rate -> rate <= 384_000 }?.toInt()
                }
            val expiry =
                url.parameters["etsp"]?.toLongOrNull()?.takeIf { it > now / 1000 && it < Long.MAX_VALUE / 1000 }?.let {
                    Instant.fromEpochMilliseconds(it * 1000)
                }
            if (url.parameters["etsp"] != null && expiry == null) return null
            return PlaybackResource(
                videoId = source.id,
                url = url.toString(),
                headers = emptyMap(),
                loudnessDb = null,
                expiresAt = minOf(expiry ?: Instant.fromEpochMilliseconds(now) + 2.minutes, Instant.fromEpochMilliseconds(now) + 2.minutes),
                mimeType = "audio/flac",
                codecs = "flac",
                sampleRate = sampleRate,
                durationSeconds = source.duration,
                clientName = "Qobuz",
                profileId = backend.profile,
                requireBoundedRange = false,
                canStoreOffline = false,
            )
        }
    }
}

internal val QobuzBackend.profile get() = "qobuz-${name.lowercase()}"

private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.takeIf { it.isNotBlank() }

private fun JsonObject.preview() = listOf("previewDetected", "preview", "is_preview").any { text(it) in listOf("true", "1") }
