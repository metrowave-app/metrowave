package com.metrolist.shared.api

import com.metrolist.innertubex.utils.YouTubeUrlParser
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlin.io.encoding.Base64

internal enum class SoundCloudKind(
    val prefix: String,
) {
    TRACK("sc-track-"),
    ARTIST("sc-artist-"),
    PLAYLIST("sc-playlist-"),
    ALBUM("sc-album-"),
}

private val soundCloudHosts = setOf("soundcloud.com", "www.soundcloud.com", "m.soundcloud.com", "on.soundcloud.com")

internal fun soundCloudPermalink(value: String): String? {
    val url = runCatching { Url(value) }.getOrNull() ?: return null
    if (url.protocol != URLProtocol.HTTPS || url.host !in soundCloudHosts || url.port != 443 ||
        url.user != null || url.password != null
    ) {
        return null
    }
    val path = url.encodedPath.trimEnd('/').takeIf { it.isNotEmpty() } ?: return null
    return "https://${url.host}$path"
}

internal fun soundCloudId(
    kind: SoundCloudKind,
    url: String,
): String? = soundCloudPermalink(url)?.let { kind.prefix + Base64.UrlSafe.encode(it.encodeToByteArray()).trimEnd('=') }

/** Public entry point for code outside this module (the desktop app's menu bar). */
fun soundCloudUrl(id: String): String? = soundCloudUrl(id, null)

internal fun soundCloudUrl(
    id: String,
    expectedKind: SoundCloudKind? = null,
): String? {
    val kind = expectedKind ?: SoundCloudKind.entries.firstOrNull { id.startsWith(it.prefix) } ?: return null
    if (!id.startsWith(kind.prefix)) return null
    val encoded = id.removePrefix(kind.prefix)
    return runCatching {
        val padded = encoded.padEnd((encoded.length + 3) / 4 * 4, '=')
        soundCloudPermalink(Base64.UrlSafe.decode(padded).decodeToString())
    }.getOrNull()
}

private val soundCloudSlug = Regex("[A-Za-z0-9_-]+")
private val reservedRoots =
    setOf("discover", "search", "charts", "stream", "stations", "you", "upload", "settings", "login", "pages", "terms-of-use")
private val profileTabs =
    setOf("tracks", "albums", "sets", "reposts", "likes", "popular-tracks", "followers", "following", "comments", "spotlight")

fun isSoundCloudTrackId(id: String): Boolean = id.startsWith(SoundCloudKind.TRACK.prefix)

fun isSoundCloudShortLink(value: String): Boolean {
    val link = soundCloudPermalink(value) ?: return false
    val prefix = "https://on.soundcloud.com/"
    return link.startsWith(prefix) && soundCloudSlug.matches(link.removePrefix(prefix))
}

fun parseSoundCloudLink(value: String): YouTubeUrlParser.ParsedUrl? {
    val url = soundCloudPermalink(value)?.let(::Url) ?: return null
    if (url.host == "on.soundcloud.com") return null
    val parts =
        url.encodedPath
            .removePrefix("/")
            .lowercase()
            .split('/')
    if (parts.any { !soundCloudSlug.matches(it) } || parts.first() in reservedRoots) return null
    val canonical = "https://soundcloud.com/" + parts.joinToString("/")
    return when {
        parts.size == 1 -> {
            soundCloudId(SoundCloudKind.ARTIST, canonical)?.let { YouTubeUrlParser.ParsedUrl.Artist(it) }
        }

        parts.size == 2 && parts[1] !in profileTabs -> {
            soundCloudId(
                SoundCloudKind.TRACK,
                canonical,
            )?.let { YouTubeUrlParser.ParsedUrl.Video(it) }
        }

        parts.size == 3 && parts[1] == "sets" -> {
            soundCloudId(
                SoundCloudKind.PLAYLIST,
                canonical,
            )?.let { YouTubeUrlParser.ParsedUrl.Playlist(it) }
        }

        else -> {
            null
        }
    }
}

internal fun soundCloudTimestamp(seconds: Long): String {
    val value = seconds.coerceAtLeast(0)
    return "${value / 60}:${(value % 60).toString().padStart(2, '0')}"
}

fun soundCloudStartPositionMs(value: String): Long {
    val parts = value.substringAfter("#t=", "").substringBefore('&').split(':')
    if (parts.size !in 1..3) return 0
    var seconds = 0L
    for ((index, part) in parts.withIndex()) {
        val digits = if (parts.size == 1) part.removeSuffix("s") else part
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return 0
        val number = digits.toLongOrNull() ?: return 0
        if ((index > 0 && number > 59) || number > Long.MAX_VALUE / 1000 || seconds > (Long.MAX_VALUE / 1000 - number) / 60) return 0
        seconds = seconds * 60 + number
    }
    return seconds * 1000
}
