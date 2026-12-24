package com.metrolist.shared.storage

import com.metrolist.shared.api.SOUNDCLOUD_DOWNLOAD_PROFILE
import com.metrolist.shared.youtube.playback.PlaybackResource
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.request
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val MAX_PLAYLIST_BYTES = 1_048_576L
private const val MAX_PLAYLIST_SEGMENTS = 5_000
private val MAP_URI = Regex("""URI="([^"]+)"""")

/** The stream SoundCloud plays, as opposed to the original file an artist offers. */
val PlaybackResource.isSoundCloudStream: Boolean
    get() = clientName == "SoundCloud" && profileId != SOUNDCLOUD_DOWNLOAD_PROFILE

internal fun isSoundCloudMediaUrl(value: String): Boolean {
    val url = runCatching { Url(value) }.getOrNull() ?: return false
    return url.protocol == URLProtocol.HTTPS && url.port == 443 && url.user == null && url.password == null &&
        (url.host.endsWith(".sndcdn.com") || url.host.endsWith(".soundcloud.cloud"))
}

/**
 * Resolves [reference] found at [base]. Ktor's takeFrom keeps the base query, which would add the playlist's
 * signature to every signed segment address and make the server refuse it.
 */
internal fun resolveUrlReference(
    base: String,
    reference: String,
): String {
    if (reference.startsWith("https://", ignoreCase = true)) return reference
    return URLBuilder(base).apply { parameters.clear() }.takeFrom(reference).buildString()
}

/** The files that make up an HLS recording, in order. Encrypted, live and partial playlists are refused. */
internal fun soundCloudPlaylistParts(
    manifestUrl: String,
    manifest: String,
): List<String> {
    val lines =
        manifest
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toList()
    require(lines.firstOrNull() == "#EXTM3U" && "#EXT-X-ENDLIST" in lines) { "Incomplete SoundCloud playlist" }
    require(lines.none { it.startsWith("#EXT-X-KEY") && "METHOD=NONE" !in it }) { "Encrypted streams cannot be saved" }
    require(lines.none { it.startsWith("#EXT-X-BYTERANGE") || it.startsWith("#EXT-X-STREAM-INF") }) {
        "Unsupported SoundCloud playlist"
    }

    val parts =
        lines.mapNotNull { line ->
            when {
                line.startsWith("#EXT-X-MAP") -> resolveUrlReference(manifestUrl, requireNotNull(MAP_URI.find(line)).groupValues[1])
                line.startsWith("#") -> null
                else -> resolveUrlReference(manifestUrl, line)
            }
        }
    require(parts.size in 1..MAX_PLAYLIST_SEGMENTS && parts.all(::isSoundCloudMediaUrl)) { "Unsupported SoundCloud playlist" }
    return parts
}

private fun containerType(
    profile: String?,
    parts: List<String>,
): String {
    val name = parts.last().substringBefore('?').lowercase()
    return when {
        profile.orEmpty().startsWith("opus") || name.endsWith(".opus") -> "audio/ogg"
        profile.orEmpty().startsWith("mp3") || name.endsWith(".mp3") -> "audio/mpeg"
        name.endsWith(".aac") -> "audio/aac"
        else -> "audio/mp4"
    }
}

/**
 * Writes a SoundCloud stream to one file through [write] and returns its audio type and size.
 * HLS segments are appended in order. [onProgress] receives an estimated total while segments arrive.
 */
suspend fun downloadSoundCloudStream(
    client: HttpClient,
    resource: PlaybackResource,
    maxBytes: Long,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    write: suspend (ByteArray, Int) -> Unit,
): Pair<String, Long> {
    require(resource.isSoundCloudStream && resource.canStoreOffline && isSoundCloudMediaUrl(resource.url)) {
        "Audio resource is not a SoundCloud stream"
    }
    var written = 0L

    suspend fun fetch(
        url: String,
        limit: Long,
        consume: suspend (ByteArray, Int) -> Unit,
    ) {
        client.prepareGet(url).execute { response ->
            val channel = response.bodyAsChannel()
            try {
                if (!response.status.isSuccess()) throw AudioRangeHttpStatusException(response.status.value)
                check(isSoundCloudMediaUrl(response.request.url.toString())) { "Audio redirect is untrusted" }
                val buffer = ByteArray(64 * 1024)
                var received = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = channel.readAvailable(buffer, 0, buffer.size)
                    if (count < 0) break
                    if (count == 0) continue
                    received += count
                    check(received <= limit) { "Audio file exceeds available storage" }
                    consume(buffer, count)
                }
                val expected = response.headers["Content-Length"]?.toLongOrNull()
                check(expected == null || expected == received) { "Downloaded audio is incomplete" }
            } finally {
                channel.cancel(null)
            }
        }
    }

    val parts =
        if (resource.isDirectFile) {
            listOf(resource.url)
        } else {
            var manifest = ByteArray(0)
            fetch(resource.url, MAX_PLAYLIST_BYTES) { bytes, count -> manifest += bytes.copyOf(count) }
            soundCloudPlaylistParts(resource.url, manifest.decodeToString())
        }
    parts.forEachIndexed { index, part ->
        fetch(part, maxBytes - written) { bytes, count ->
            write(bytes, count)
            written += count
        }
        onProgress(written, written * parts.size / (index + 1))
    }
    check(written >= MINIMUM_AUDIO_BYTES) { "Downloaded audio is too small" }
    return containerType(resource.profileId, parts) to written
}
