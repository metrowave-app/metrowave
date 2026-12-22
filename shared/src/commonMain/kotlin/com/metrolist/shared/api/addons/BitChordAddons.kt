package com.metrolist.shared.api.addons

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.metrolist.shared.api.isSoundCloudTrackId
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackResource
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import io.ktor.utils.io.readAvailable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.Buffer
import kotlinx.io.readString
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

@Serializable
internal data class AddonSetting(
    val key: String,
    val default: String? = null,
    val options: Map<String, String> = emptyMap(),
)

@Serializable
internal data class InstalledAddon(
    val key: String,
    val base: String,
    val name: String,
    val version: String,
    val settings: List<AddonSetting>,
    val allowsDownloads: Boolean,
    val requiresLossless: Boolean,
    val hasStream: Boolean,
    val enabled: Boolean = true,
    val quality: String? = null,
) {
    val profile get() = "bc-addon-$key"
    val qualitySetting get() = settings.firstOrNull { it.key == "quality" }
}

private val trackEncoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

internal val String.isAddonTrack get() = startsWith("bc-addon-")

internal object BitChordAddons {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = SynchronizedObject()
    val client by lazy { BitChordClient(createHttpClient()) }
    val installed: List<InstalledAddon> by derivedStateOf {
        runCatching { json.decodeFromString<List<InstalledAddon>>(Settings.shared.bitChordAddons) }.getOrDefault(emptyList())
    }

    fun edit(change: (List<InstalledAddon>) -> List<InstalledAddon>) {
        synchronized(lock) {
            Settings.shared.bitChordAddons = json.encodeToString(change(installed))
        }
    }

    fun install(addon: InstalledAddon) =
        edit { current ->
            if (current.any { it.base == addon.base }) throw AddonException(AddonIssue.DUPLICATE)
            current + addon
        }
}

internal enum class AddonIssue { ADDRESS, MANIFEST, AUTH, DUPLICATE, NETWORK }

internal class AddonException(
    val issue: AddonIssue,
) : Exception(issue.name)

private class AddonHttpException(
    val status: Int,
) : Exception("HTTP $status")

private fun JsonObject.text(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.takeIf { it.isNotBlank() }

private fun JsonObject.flag(
    key: String,
    default: Boolean = false,
): Boolean = text(key)?.let { it.equals("true", true) || it == "1" } ?: default

private fun JsonObject.isEncrypted(): Boolean = text("encrypted")?.lowercase() !in setOf(null, "none", "false", "0")

private fun JsonObject.objects(key: String): List<JsonObject> = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

private fun webUrl(value: String?): Url? {
    if (value == null || !value.startsWith("https://", true)) return null
    return runCatching { Url(value) }.getOrNull()?.takeIf {
        it.protocol == URLProtocol.HTTPS && it.host.isNotBlank() && it.user == null && it.password == null
    }
}

internal class BitChordClient(
    private val http: HttpClient,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val manifests = linkedMapOf<String, Pair<Long, InstalledAddon>>()
    private val manifestLock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun request(
        base: String,
        path: List<String>,
        params: Map<String, String> = emptyMap(),
    ): JsonObject {
        val address =
            URLBuilder(base)
                .apply {
                    appendPathSegments(path, encodeSlash = true)
                    params.forEach { (k, v) -> parameters.append(k, v) }
                }.build()
        return http.prepareGet(address).execute { response ->
            if (response.status.value in listOf(401, 403)) throw AddonException(AddonIssue.AUTH)
            if (response.status.value !in 200..299) throw AddonHttpException(response.status.value)
            val bytes = Buffer()
            val chunk = ByteArray(8192)
            val channel = response.bodyAsChannel()
            while (true) {
                val count = channel.readAvailable(chunk, 0, chunk.size)
                if (count < 0) break
                if (bytes.size + count > 2_097_152L) throw AddonException(AddonIssue.MANIFEST)
                bytes.write(chunk, 0, count)
            }
            try {
                json.parseToJsonElement(bytes.readString()) as? JsonObject ?: throw AddonException(AddonIssue.MANIFEST)
            } catch (_: SerializationException) {
                throw AddonException(AddonIssue.MANIFEST)
            }
        }
    }

    suspend fun inspect(raw: String): InstalledAddon {
        val url =
            webUrl(raw.trim())?.takeIf { it.parameters.isEmpty() && it.fragment.isEmpty() } ?: throw AddonException(AddonIssue.ADDRESS)
        val path = url.toString().trimEnd('/')
        val base = if (path.substringAfterLast('/').endsWith(".json", true)) path.substringBeforeLast('/') else path
        val manifest =
            try {
                withTimeoutOrNull(8_000) { request(base, listOf("manifest.json")) } ?: throw AddonException(AddonIssue.NETWORK)
            } catch (e: AddonHttpException) {
                if (e.status != 404) throw e
                // Older sources publish only /search and /stream. Require a real search envelope.
                val probe = withTimeoutOrNull(5_000) { request(base, listOf("search"), mapOf("q" to "music")) }
                if (probe?.get("tracks") !is JsonArray) throw AddonException(AddonIssue.MANIFEST)
                JsonObject(mapOf("id" to JsonPrimitive(url.host)))
            }
        if (manifest.flag("bitchordAuth")) throw AddonException(AddonIssue.AUTH)
        val id = manifest.text("id") ?: throw AddonException(AddonIssue.MANIFEST)
        val resources = (manifest["resources"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.lowercase() }
        if (resources.isNotEmpty() && "search" !in resources) throw AddonException(AddonIssue.MANIFEST)
        val settings =
            manifest.objects("settings").mapNotNull { field ->
                val key = field.text("key")?.takeUnless { it in setOf("q", "title", "artist") } ?: return@mapNotNull null
                val options =
                    field
                        .objects("options")
                        .mapNotNull { option ->
                            option.text("value")?.let { it to (option.text("label") ?: it) }
                        }.toMap()
                AddonSetting(key, field.text("default"), options)
            }
        return InstalledAddon(
            key = trackEncoding.encode(DeviceCrypto.sha256(base.encodeToByteArray())),
            base = base,
            name = manifest.text("name") ?: id,
            version = manifest.text("version").orEmpty(),
            settings = settings,
            allowsDownloads = manifest.flag("allowDownloads", true),
            requiresLossless = manifest.flag("checkValidLossless"),
            hasStream = resources.isEmpty() || "stream" in resources,
        ).also { addon ->
            synchronized(manifestLock) {
                manifests.remove(base)
                manifests[base] = nowMs() to addon
                if (manifests.size > 64) manifests.remove(manifests.keys.first())
            }
        }
    }

    private suspend fun current(saved: InstalledAddon): InstalledAddon {
        val cached = synchronized(manifestLock) { manifests[saved.base] }
        val manifest = cached?.takeIf { nowMs() - it.first in 0L until 900_000L }?.second ?: inspect(saved.base)
        val selected = saved.quality?.takeIf { it in manifest.qualitySetting?.options.orEmpty() }
        return manifest.copy(key = saved.key, enabled = saved.enabled, quality = selected)
    }

    private fun parameters(
        addon: InstalledAddon,
        tier: String,
    ): Map<String, String> =
        buildMap {
            addon.settings.forEach { setting -> setting.default?.let { put(setting.key, it) } }
            val field = addon.qualitySetting
            put("quality", addon.quality ?: field?.default ?: field?.options?.keys?.firstOrNull { it.equals(tier, true) } ?: tier)
        }

    private suspend fun rows(
        addon: InstalledAddon,
        query: String,
        tier: String,
        song: SongItem? = null,
    ): List<JsonObject> {
        val params = parameters(addon, tier).toMutableMap()
        params["q"] = query
        song?.let {
            params["title"] = it.title
            it.artists.firstOrNull()?.let { artist -> params["artist"] = artist.name }
        }
        val response = request(addon.base, listOf("search"), params)
        check(response["tracks"] is JsonArray)
        return response.objects("tracks").filter { it.text("id") != null && it.text("title") != null }.take(100)
    }

    private fun song(
        addon: InstalledAddon,
        row: JsonObject,
    ) = SongItem(
        id = "${addon.profile}.${trackEncoding.encode(row.text("id").orEmpty().encodeToByteArray())}",
        title = row.text("title").orEmpty(),
        thumbnail = webUrl(row.text("artworkURL") ?: row.text("albumArtworkURL"))?.toString(),
        artists = listOfNotNull(row.text("artist")?.let { ArtistTiny(null, it) }),
        album = row.text("album")?.let { AlbumTiny(null, it) },
        duration =
            row
                .text("duration")
                ?.toDoubleOrNull()
                ?.takeIf { it > 0 && it.isFinite() }
                ?.toLong(),
    )

    suspend fun search(
        addons: List<InstalledAddon>,
        query: String,
        losslessOutput: () -> Boolean = ::addonLosslessOutput,
    ): SearchResultPage =
        coroutineScope {
            if (query.isBlank()) return@coroutineScope SearchResultPage(emptyList())
            val results =
                addons
                    .filter { it.enabled }
                    .map { addon ->
                        async {
                            bestEffort(6_000) {
                                val active = current(addon)
                                if (active.requiresLossless && !losslessOutput()) return@bestEffort emptyList()
                                rows(active, query.trim(), "HIGH").map { song(active, it) }
                            }
                        }
                    }.awaitAll()
            SearchResultPage(
                results.filterNotNull().flatten().distinctBy { it.id },
                onlineSearchFailed =
                    results.isNotEmpty() && results.all { it == null },
            )
        }

    suspend fun resolve(
        addons: List<InstalledAddon>,
        videoId: String,
        source: SongItem?,
        tier: String,
        download: Boolean,
        allowHls: Boolean,
        excluded: Set<String>,
        losslessOutput: Boolean,
    ): PlaybackResource? {
        val explicit = videoId.isAddonTrack
        if (!explicit && (!isSoundCloudTrackId(videoId) || source == null || source.artists.isEmpty())) return null
        val sources = addons.filter { it.enabled && it.profile !in excluded && (!explicit || videoId.startsWith("${it.profile}.")) }
        for (saved in sources) {
            val resource =
                bestEffort(if (explicit) 8_000L else 2_500L) {
                    val addon = current(saved)
                    if ((download && !addon.allowsDownloads) || (addon.requiresLossless && !losslessOutput)) return@bestEffort null
                    val query = listOfNotNull(source?.title, source?.artists?.firstOrNull()?.name).joinToString(" ")
                    val match =
                        if (explicit) {
                            null
                        } else {
                            val original = source ?: return@bestEffort null
                            rows(addon, query, tier, original).firstOrNull { sameRecording(original, it) } ?: return@bestEffort null
                        }
                    val id =
                        if (explicit) {
                            trackEncoding.decode(videoId.removePrefix("${addon.profile}.")).decodeToString(throwOnInvalidSequence = true)
                        } else {
                            match?.text("id") ?: return@bestEffort null
                        }
                    val stream =
                        if (addon.hasStream) {
                            try {
                                request(addon.base, listOf("stream", id), parameters(addon, tier))
                            } catch (e: AddonHttpException) {
                                if (e.status !in listOf(404, 405)) throw e
                                null
                            }
                        } else {
                            null
                        }
                    if (stream?.isEncrypted() == true || stream?.text("error") != null) return@bestEffort null
                    val response =
                        if (stream?.text("url") != null) {
                            stream
                        } else {
                            val row =
                                match ?: if (query.isBlank()) null else rows(addon, query, tier, source).firstOrNull { it.text("id") == id }
                            row ?: return@bestEffort null
                        }
                    val url = webUrl(response.text("url") ?: response.text("streamURL")) ?: return@bestEffort null
                    val mime = mediaType(response, url)
                    if (response.isEncrypted() || ((!allowHls || download) && mime in playlistMimes)) return@bestEffort null
                    PlaybackResource(
                        videoId = videoId,
                        url = url.toString(),
                        headers = emptyMap(),
                        loudnessDb = null,
                        expiresAt = Clock.System.now() + 2.minutes,
                        durationSeconds = source?.duration,
                        mimeType = mime,
                        codecs = response.text("codec") ?: response.text("fileCodec"),
                        sampleRate =
                            response.text("sampleRate")?.toDoubleOrNull()?.let {
                                if (it <
                                    1000
                                ) {
                                    (it * 1000).toInt()
                                } else {
                                    it.toInt()
                                }
                            },
                        bitrate =
                            response
                                .text(
                                    "bitrate",
                                )?.toDoubleOrNull()
                                ?.let { if (it < 10_000) (it * 1000).toInt() else it.toInt() },
                        clientName = addon.name,
                        profileId = addon.profile,
                        canStoreOffline = addon.allowsDownloads,
                        requireBoundedRange = false,
                    )
                }
            if (resource != null) return resource
        }
        return null
    }

    private fun sameRecording(
        source: SongItem,
        row: JsonObject,
    ): Boolean {
        fun normalized(value: String) = value.lowercase().filter(Char::isLetterOrDigit)
        if (normalized(source.title).isEmpty() || normalized(source.title) != normalized(row.text("title").orEmpty())) return false
        val artist = normalized(row.text("artist").orEmpty())
        if (artist.isEmpty() || source.artists.none { normalized(it.name) == artist }) return false
        val seconds = row.text("duration")?.toDoubleOrNull()
        return source.duration == null || seconds == null || abs(source.duration - seconds) <= 5
    }

    private fun mediaType(
        item: JsonObject,
        url: Url,
    ): String? {
        val declared = item.text("mimeType") ?: item.text("mediaType")
        val hints =
            listOfNotNull(
                declared,
                item.text("manifest"),
                item.text("container"),
                item.text("format"),
                url.encodedPath.substringAfterLast('.'),
            ).joinToString(" ")
                .lowercase()
        return when {
            listOf("mpegurl", "m3u8", "hls").any { it in hints } -> playlistMimes[0]
            listOf("dash", "mpd").any { it in hints } -> playlistMimes[1]
            declared?.startsWith("audio/") == true -> declared
            "flac" in hints -> "audio/flac"
            "mp3" in hints -> "audio/mpeg"
            "m4a" in hints || "mp4" in hints || "alac" in hints -> "audio/mp4"
            "ogg" in hints || "opus" in hints -> "audio/ogg"
            "aac" in hints -> "audio/aac"
            "wav" in hints -> "audio/wav"
            else -> null
        }
    }

    private val playlistMimes = listOf("application/x-mpegURL", "application/dash+xml")

    private suspend fun <T> bestEffort(
        timeout: Long,
        block: suspend () -> T,
    ): T? =
        try {
            withTimeoutOrNull(timeout) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}

internal expect fun addonLosslessOutput(): Boolean
