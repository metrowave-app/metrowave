package com.metrolist.shared.api

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.albums
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.top_tracks
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.HomePageData
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.youtube.playback.PlaybackResource
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jetbrains.compose.resources.getString
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal actual fun createSoundCloudCatalog(): SoundCloudCatalog? = SoundCloudCatalog

private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.obj(key: String) = this[key] as? JsonObject

private fun JsonObject.rows(key: String) = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

private fun JsonObject.number(key: String) = text(key)?.toLongOrNull()?.takeIf { it >= 0 }

private fun JsonObject.id(kind: SoundCloudKind) = text("permalink_url")?.let { soundCloudId(kind, it) }

// A preview reports its own length as the duration.
private fun JsonObject.duration() = (number("full_duration") ?: number("duration"))?.div(1000)

private fun JsonObject.restricted() = text("policy") in setOf("SNIP", "BLOCK")

private fun JsonObject.playable() = text("streamable") == "true" && text("policy") in setOf("ALLOW", "MONETIZE")

private fun JsonObject.uploaders() =
    listOfNotNull(
        obj("user")?.let { user ->
            user.text("username")?.let { ArtistTiny(user.id(SoundCloudKind.ARTIST), it, user.text("avatar_url")) }
        },
    )

private fun JsonObject.song(): SongItem? {
    return SongItem(
        id = id(SoundCloudKind.TRACK) ?: return null,
        title = text("title") ?: return null,
        thumbnail = text("artwork_url") ?: obj("user")?.text("avatar_url"),
        artists = uploaders(),
        album = null,
        duration = duration(),
        isUnavailable = !playable() && !restricted(),
    )
}

private fun JsonObject.artistItem(): ArtistItem? {
    return ArtistItem(
        id = id(SoundCloudKind.ARTIST) ?: return null,
        title = text("username") ?: return null,
        thumbnail = text("avatar_url"),
        subscribers = text("followers_count"),
        description = text("description"),
        banner = obj("visuals")?.rows("visuals")?.firstOrNull()?.text("visual_url"),
    )
}

private fun JsonObject.setItem(): PlaylistItem? {
    return PlaylistItem(
        id = id(SoundCloudKind.PLAYLIST) ?: return null,
        title = text("title") ?: return null,
        thumbnail = text("artwork_url") ?: rows("tracks").firstNotNullOfOrNull { it.text("artwork_url") },
        author = obj("user")?.text("username"),
        songCount = text("track_count"),
        description = text("description"),
    )
}

private fun JsonObject.item(album: Boolean = false): YTItem? {
    return when (text("kind")) {
        "track" -> {
            song()
        }

        "user" -> {
            artistItem()
        }

        "playlist", "system-playlist" -> {
            val set = setItem() ?: return null
            if (album || text("is_album") == "true") {
                AlbumItem(
                    id(SoundCloudKind.ALBUM) ?: return null,
                    set.title,
                    set.thumbnail,
                    uploaders(),
                    playlistId = set.id,
                    songCount = text("track_count")?.toIntOrNull(),
                )
            } else {
                set
            }
        }

        else -> {
            null
        }
    }
}

private fun JsonElement.collection(): List<JsonObject> =
    if (this is JsonArray) filterIsInstance<JsonObject>() else jsonObject.rows("collection")

private fun JsonElement.next() = (this as? JsonObject)?.text("next_href")?.takeIf { soundCloudApiUrl(it) != null }

private suspend fun <T> optional(block: suspend () -> T): T? =
    try {
        block()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

actual object SoundCloudCatalog {
    private val http by lazy { createHttpClient() }
    private val links by lazy { http.config { followRedirects = false } }
    private val api by lazy { SoundCloudWebClient(http) }

    internal suspend fun accountWebClientId(): String = api.clientId()

    private val lock = Mutex()
    private val resolving = mutableMapOf<String, CompletableDeferred<JsonObject>>()
    private val resolved = mutableMapOf<String, Pair<TimeMark, JsonObject>>()
    private var locale = ""
    private var region = ""

    actual fun setLocale(
        language: String,
        country: String,
    ) {
        locale = language
        region = country
    }

    private suspend fun resolve(
        id: String,
        refresh: Boolean = false,
    ): JsonObject {
        val url = requireNotNull(soundCloudUrl(id))
        while (true) {
            val request = CompletableDeferred<JsonObject>()
            val pending =
                lock.withLock {
                    if (!refresh) resolved[url]?.takeIf { it.first.elapsedNow() < 2.minutes }?.let { return it.second }
                    resolving.getOrPut(url) { request }
                }
            if (pending !== request) {
                try {
                    return pending.await()
                } catch (_: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    lock.withLock { if (resolving[url] === pending) resolving.remove(url) }
                    continue
                }
            }
            try {
                val data = api.get("$SOUNDCLOUD_API/resolve", "url" to url).jsonObject
                lock.withLock {
                    if (resolved.size >= 64) resolved.remove(resolved.keys.first())
                    resolved[url] = TimeSource.Monotonic.markNow() to data
                }
                request.complete(data)
                return data
            } catch (error: Throwable) {
                request.completeExceptionally(error)
                throw error
            } finally {
                withContext(NonCancellable) {
                    lock.withLock { if (resolving[url] === request) resolving.remove(url) }
                }
            }
        }
    }

    private suspend fun page(
        path: String,
        next: String?,
        vararg params: Pair<String, String>,
    ): JsonElement {
        if (next != null) {
            require(soundCloudApiUrl(next)?.encodedPath == "/$path")
            return api.get(next)
        }
        return api.get("$SOUNDCLOUD_API/$path", "limit" to "50", "linked_partitioning" to "1", *params)
    }

    actual suspend fun home(continuation: String?): HomePageData {
        val params =
            buildList {
                if (locale.isNotBlank()) add("locale" to locale)
                if (region.isNotBlank()) add("region" to region)
            }
        val data = page("mixed-selections", continuation, *params.toTypedArray())
        val sections =
            data.collection().mapNotNull { selection ->
                val items =
                    selection
                        .obj("items")
                        ?.rows("collection")
                        .orEmpty()
                        .mapNotNull { it.item() }
                if (items.isEmpty()) null else HomeSection(selection.text("title") ?: "SoundCloud", items)
            }
        return HomePageData(sections = sections, continuation = data.next())
    }

    actual suspend fun search(
        query: String,
        filter: SearchFilter?,
        continuation: String?,
    ): SearchResultPage {
        if (query.isBlank()) return SearchResultPage(emptyList())
        val path =
            when (filter) {
                null -> "search"
                SearchFilter.SONG -> "search/tracks"
                SearchFilter.ARTIST, SearchFilter.PROFILE -> "search/users"
                SearchFilter.ALBUM -> "search/albums"
                SearchFilter.FEATURED_PLAYLIST, SearchFilter.COMMUNITY_PLAYLIST -> "search/playlists"
                else -> return SearchResultPage(emptyList())
            }
        val data = page(path, continuation, "q" to query)
        return SearchResultPage(data.collection().mapNotNull { it.item(filter == SearchFilter.ALBUM) }.distinctBy { it.id }, data.next())
    }

    actual suspend fun suggestions(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        return api
            .get("$SOUNDCLOUD_API/search/queries", "q" to query, "limit" to "10")
            .collection()
            .mapNotNull { it.text("query") }
            .distinct()
    }

    actual suspend fun artist(id: String): ArtistPageResult =
        coroutineScope {
            val profile = resolve(id)
            val header = requireNotNull(profile.artistItem())
            val userId = requireNotNull(profile.number("id"))
            val tracks = async { artistTrackPage(id) }
            val albums = async { optional { page("users/$userId/albums", null).collection().mapNotNull { it.item(true) } }.orEmpty() }
            val sets = async { optional { page("users/$userId/playlists", null).collection().mapNotNull { it.item() } }.orEmpty() }
            val title = getString(Res.string.top_tracks)
            val songs = tracks.await()
            ArtistPageResult(
                sections =
                    buildMap {
                        put("header", listOf(header))
                        if (songs.songs.isNotEmpty()) put(title, songs.songs)
                        albums.await().takeIf { it.isNotEmpty() }?.let { put(getString(Res.string.albums), it) }
                        sets.await().takeIf { it.isNotEmpty() }?.let { put(getString(Res.string.playlists), it) }
                    },
                sectionBrowseIds = mapOf(title to ("VLOL$id" to null)),
                sectionContinuations = mapOf(title to songs.continuationFor(id)),
            )
        }

    actual suspend fun artistThumbnail(id: String): String? = resolve(id).text("avatar_url")

    actual suspend fun expandShortLink(url: String): String? {
        if (!isSoundCloudShortLink(url)) return null
        return optional {
            var current = url
            repeat(4) {
                val response = links.get(current)
                val destination = response.headers[HttpHeaders.Location] ?: return@optional null
                val target =
                    if (destination.startsWith('/') && !destination.startsWith("//")) {
                        "https://on.soundcloud.com$destination"
                    } else {
                        destination
                    }
                if (parseSoundCloudLink(target) != null) {
                    return@optional URLBuilder(Url(target))
                        .apply {
                            if (fragment.isEmpty()) fragment = Url(url).fragment
                        }.buildString()
                }
                if (!isSoundCloudShortLink(target)) return@optional null
                current = target
            }
            null
        }
    }

    actual suspend fun artistTrackPage(
        id: String,
        continuation: String?,
    ): SoundCloudArtistTrackPage {
        val artistId = requireNotNull(resolve(id).number("id"))
        val data = page("users/$artistId/tracks", continuation)
        return SoundCloudArtistTrackPage(data.collection().mapNotNull { it.song() }, data.next())
    }

    actual suspend fun artistTracks(id: String): List<SongItem> {
        val songs = mutableListOf<SongItem>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = artistTrackPage(id, cursor)
            songs += page.songs
            cursor = page.next
        } while (cursor != null && seen.add(cursor))
        return songs.distinctBy { it.id }
    }

    actual suspend fun playlist(
        id: String,
        continuation: String?,
    ): SoundCloudPlaylistPage {
        val set = resolve(id)
        val tracks = set.rows("tracks")
        val offset = continuation?.let { it.toInt().also { value -> require(value in 0..tracks.size) } } ?: 0
        val batch = tracks.drop(offset).take(50)
        val missing = batch.filter { it.text("permalink_url") == null }.mapNotNull { it.number("id") }
        val hydrated =
            if (missing.isEmpty()) {
                emptyMap()
            } else {
                api.get("$SOUNDCLOUD_API/tracks", "ids" to missing.joinToString(",")).collection().associateBy { it.number("id") }
            }
        val songs = batch.mapNotNull { (hydrated[it.number("id")] ?: it).song() }
        val next = (offset + batch.size).takeIf { it < tracks.size }?.toString()
        return SoundCloudPlaylistPage(if (continuation == null) set.setItem() else null, songs, next)
    }

    actual suspend fun track(id: String): SongItem? = if (soundCloudUrl(id, SoundCloudKind.TRACK) == null) null else resolve(id).song()

    actual suspend fun isRestricted(id: String): Boolean = soundCloudUrl(id, SoundCloudKind.TRACK) != null && resolve(id).restricted()

    actual suspend fun trackDetails(id: String): SongWatchInformation? {
        if (soundCloudUrl(id, SoundCloudKind.TRACK) == null) return null
        val track = resolve(id)
        return SongWatchInformation(
            artist = track.obj("user")?.text("username"),
            likeCount = track.number("likes_count"),
            viewCount = track.number("playback_count"),
            description = track.text("description"),
        )
    }

    actual suspend fun relatedTracks(id: String): List<SongItem> {
        val trackId = requireNotNull(resolve(id).number("id"))
        return page("tracks/$trackId/related", null).collection().mapNotNull { it.song() }
    }

    actual suspend fun comments(
        id: String,
        next: String?,
    ): CommentsPage {
        val trackId = requireNotNull(resolve(id).number("id"))
        val page = page("tracks/$trackId/comments", next, "threaded" to "0")
        val comments =
            page.collection().mapNotNull { row ->
                val user = row.obj("user")
                TrackComment(
                    row.text("id") ?: return@mapNotNull null,
                    user?.text("username").orEmpty(),
                    user?.text("avatar_url"),
                    row.text("body") ?: return@mapNotNull null,
                    row.number("timestamp"),
                    row.text("created_at")?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() },
                )
            }
        return CommentsPage(comments, page.next())
    }

    actual suspend fun stream(
        id: String,
        quality: AudioQuality,
        allowHls: Boolean,
        refresh: Boolean,
        excludedProfiles: Set<String>,
    ): PlaybackResource {
        val track = resolve(id, refresh)
        if (!track.playable()) throw StreamResolveException(StreamResolveException.Reason.UNAVAILABLE, "SoundCloud track unavailable")
        val authorization = track.text("track_authorization")?.let { arrayOf("track_authorization" to it) } ?: emptyArray()
        for (format in iosSoundCloudFormats(track, quality, allowHls, excludedProfiles)) {
            val url = optional { api.get(format.endpoint, *authorization).jsonObject.text("url") } ?: continue
            if (!url.startsWith("https://")) continue
            return PlaybackResource(
                id,
                url,
                emptyMap(),
                null,
                null,
                durationSeconds = track.duration(),
                mimeType = if (format.hls) "application/x-mpegURL" else format.mime,
                bitrate = format.kbps.takeIf { it > 0 }?.times(1000),
                clientName = "SoundCloud",
                profileId = format.profile,
                requireBoundedRange = false,
            )
        }
        throw StreamResolveException(StreamResolveException.Reason.NO_PLAYABLE_STREAM, "No compatible SoundCloud stream")
    }
}

internal data class IosSoundCloudFormat(
    val endpoint: String,
    val profile: String,
    val mime: String,
    val kbps: Int,
    val hls: Boolean,
)

private val bitrate = Regex("""(?:^|_)(\d{2,3})k(?:_|$)""")

internal fun iosSoundCloudFormats(
    track: JsonObject,
    quality: AudioQuality,
    allowHls: Boolean,
    excluded: Set<String>,
): List<IosSoundCloudFormat> {
    if (!track.playable()) return emptyList()
    return track
        .obj("media")
        ?.rows("transcodings")
        .orEmpty()
        .mapNotNull { row ->
            val format = row.obj("format") ?: return@mapNotNull null
            val protocol = format.text("protocol")
            val hls = protocol == "hls"
            if (protocol != "progressive" && !(hls && allowHls)) return@mapNotNull null
            if (row.text("snipped") == "true") return@mapNotNull null
            val mime = format.text("mime_type")?.substringBefore(';') ?: return@mapNotNull null
            if (mime !in setOf("audio/mpeg", "audio/mp4", "audio/aac")) return@mapNotNull null
            val preset = row.text("preset") ?: return@mapNotNull null
            val profile = "$preset/$protocol"
            if (profile in excluded || preset in excluded) return@mapNotNull null
            val endpoint = row.text("url")?.takeIf { soundCloudApiUrl(it) != null } ?: return@mapNotNull null
            val kbps =
                bitrate
                    .find(preset)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull() ?: if (mime == "audio/mpeg") 128 else 0
            IosSoundCloudFormat(endpoint, profile, mime, kbps, hls)
        }.sortedWith(
            compareBy<IosSoundCloudFormat> { quality == AudioQuality.MP4 && it.mime !in setOf("audio/mp4", "audio/aac") }
                .thenBy { it.kbps == 0 }
                .thenBy { if (quality == AudioQuality.LOW) it.kbps else -it.kbps }
                .thenBy { it.hls },
        )
}

internal actual suspend fun soundCloudAccountWebClientId(): String = SoundCloudCatalog.accountWebClientId()
