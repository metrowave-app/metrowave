package com.metrolist.shared.api

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackResource
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import io.ktor.http.isSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val SOUNDCLOUD_PUBLIC_ACCOUNT_API = "https://api.soundcloud.com"
private const val SOUNDCLOUD_WEB_API = "https://api-v2.soundcloud.com"
private val sessionHosts = setOf("soundcloud.com", "www.soundcloud.com", "m.soundcloud.com", "secure.soundcloud.com")
private val tokenPattern = Regex("[A-Za-z0-9._~+/=-]{16,4096}")
private val redirectStatusCodes = setOf(301, 302, 303, 307, 308)
private val playlistIdPattern = Regex("(soundcloud:playlists:)?[0-9]+")

const val SOUNDCLOUD_SIGN_IN_URL = "https://soundcloud.com/signin"

fun soundCloudSignInOrigin(url: String): Boolean {
    val parsed = runCatching { Url(url) }.getOrNull() ?: return false
    return parsed.isHttpsOn(sessionHosts)
}

fun soundCloudBrowserToken(value: String?): String? =
    value
        ?.takeIf { it.length <= 12_288 }
        ?.let { runCatching { it.decodeURLPart() }.getOrNull() }
        ?.trim('"')
        ?.takeIf(tokenPattern::matches)

fun soundCloudSessionCookie(cookies: String?): String? =
    cookies
        ?.split(';')
        ?.firstNotNullOfOrNull { cookie ->
            val entry = cookie.trim()
            if (entry.substringBefore('=') == "oauth_token") soundCloudBrowserToken(entry.substringAfter('=', "")) else null
        }

// Called only on an HTTPS SoundCloud page after the user opens the sign-in flow.
const val SOUNDCLOUD_BROWSER_TOKEN_SCRIPT =
    "(() => window.SC?.connector?.oauth_token ?? window.__sc_token ?? localStorage.getItem('oauth_token') ?? null)()"

internal object SoundCloudAccount {
    var libraryRevision by mutableLongStateOf(0L)
        private set

    fun refreshLibrary() {
        libraryRevision++
    }

    private val client by lazy {
        HttpClient {
            followRedirects = false
            install(HttpTimeout) { requestTimeoutMillis = 15_000 }
        }
    }

    fun disconnect() {
        Settings.shared.soundCloudSession = ""
        Settings.shared.soundCloudProfile = ""
    }

    suspend fun connect(token: String) {
        check(tokenPattern.matches(token))
        val previous = Settings.shared.soundCloudSession
        val profile = session(token).profile
        currentCoroutineContext().ensureActive()
        check(previous == Settings.shared.soundCloudSession)
        profile?.let { cacheProfile(token, it) }
        Settings.shared.soundCloudSession = token
    }

    suspend fun playlists(token: String): List<AccountPlaylist> {
        val session = session(token)
        val items =
            if (session.origin == SOUNDCLOUD_WEB_API) {
                session.collection("/users/${session.userId}/playlists/liked_and_owned?limit=100")
            } else {
                coroutineScope {
                    val mine = async { session.collection("/me/playlists?show_tracks=false&linked_partitioning=true&limit=100") }
                    val likes = async { session.collection("/me/likes/playlists?linked_partitioning=true&limit=100") }
                    mine.await() + likes.await()
                }
            }
        return items.mapNotNull { (it.objectValue("playlist") ?: it).toPlaylist() }.distinctBy { it.id }
    }

    suspend fun likedTracks(token: String): List<SongItem> = accountLikes(token, preview = true).songs

    suspend fun accountLikes(
        token: String,
        preview: Boolean = false,
    ): PlaylistTracks {
        val limit = if (preview) 24 else 100
        val session = session(token)
        val path =
            if (session.origin == SOUNDCLOUD_WEB_API) {
                "/users/${session.userId}/track_likes?limit=$limit"
            } else {
                "/me/likes/tracks?linked_partitioning=true&limit=$limit"
            }
        val tracks = session.collection(path, maxPages = if (preview) 1 else MAX_PAGES).map { it.objectValue("track") ?: it }
        val songs = tracks.mapNotNull { it.toLibrarySong() }.distinctBy(SongItem::id)
        return PlaylistTracks(songs, tracks.size - songs.size, session.editableTracks(tracks))
    }

    suspend fun setLiked(
        token: String,
        trackId: String,
        liked: Boolean,
    ) {
        require(trackId.matches(Regex("[0-9]+")))
        check(token == Settings.shared.soundCloudSession)
        val session = Session(SOUNDCLOUD_PUBLIC_ACCOUNT_API, token)
        session.updateLike(trackId, liked)
        if (token == Settings.shared.soundCloudSession) refreshLibrary()
    }

    // Following goes through the website's API, which is the one the browser oauth_token belongs to.
    suspend fun isFollowing(
        token: String,
        artistId: String,
    ): Boolean {
        val session = webSession(token)
        val me = session.get("$SOUNDCLOUD_WEB_API/me") as? JsonObject
        val myId = me?.let(::soundCloudUserId) ?: error("Invalid SoundCloud profile")
        val userId = session.resolveUserId(artistId)
        return session.collection("/users/$myId/followings?limit=200").any { soundCloudUserId(it) == userId }
    }

    suspend fun setFollowing(
        token: String,
        artistId: String,
        following: Boolean,
    ) {
        val session = webSession(token)
        val userId = session.resolveUserId(artistId)
        check(token == Settings.shared.soundCloudSession)
        session.updateFollowing(userId, following)
    }

    private suspend fun webSession(token: String): Session {
        check(tokenPattern.matches(token))
        return Session(SOUNDCLOUD_WEB_API, token, webClientId = soundCloudAccountWebClientId())
    }

    suspend fun playlistTracks(
        token: String,
        playlist: AccountPlaylist,
    ): PlaylistTracks {
        val session = session(token)
        val id =
            if (session.origin == SOUNDCLOUD_WEB_API) {
                playlist.id.substringAfterLast(':')
            } else if (':' in playlist.id) {
                playlist.id
            } else {
                "soundcloud:playlists:${playlist.id}"
            }
        val tracks =
            if (session.origin == SOUNDCLOUD_WEB_API) {
                val detail = session.get("${session.origin}/playlists/$id?representation=full") as? JsonObject ?: error("Invalid playlist")
                val listed = (detail["tracks"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                val hydrated =
                    listed
                        .filter { it.text("permalink_url") == null }
                        .mapNotNull { it.text("id")?.takeIf { id -> id.all(Char::isDigit) }?.takeIf(String::isNotEmpty) }
                        .distinct()
                        .chunked(50)
                        .flatMap { ids -> session.collection("/tracks?ids=${ids.joinToString(",")}", maxPages = 1) }
                        .mapNotNull { track -> track.text("id")?.let { it to track } }
                        .toMap()
                listed.map { track -> hydrated[track.text("id")] ?: track }
            } else {
                session.collection("/playlists/$id/tracks?linked_partitioning=true&limit=100")
            }
        val songs = tracks.mapNotNull { it.toLibrarySong() }
        return PlaylistTracks(
            songs,
            (maxOf(playlist.trackCount ?: 0, tracks.size) - songs.size).coerceAtLeast(0),
            session.editableTracks(tracks),
        )
    }

    suspend fun download(trackId: String): PlaybackResource {
        val permalink =
            soundCloudUrl(trackId, SoundCloudKind.TRACK)
                ?: throw SoundCloudDownloadException(SoundCloudDownloadFailure.INVALID_RESPONSE)
        val token = Settings.shared.soundCloudSession
        if (!tokenPattern.matches(token)) throw SoundCloudDownloadException(SoundCloudDownloadFailure.SIGN_IN)
        val session = Session(SOUNDCLOUD_WEB_API, token, webClientId = soundCloudAccountWebClientId())
        try {
            val resolveUrl = URLBuilder(Url("$SOUNDCLOUD_WEB_API/resolve")).apply { parameters.append("url", permalink) }.build()
            val track =
                session.get(resolveUrl.toString(), followResolveRedirect = true) as? JsonObject
                    ?: throw SoundCloudDownloadException(SoundCloudDownloadFailure.INVALID_RESPONSE)
            val id = soundCloudDownloadTrackId(track)
            if (id == null) {
                val reason =
                    if (track.text("kind") == "track" &&
                        (track.text("downloadable") == "false" || track.text("has_downloads_left") == "false")
                    ) {
                        SoundCloudDownloadFailure.UNAVAILABLE
                    } else {
                        SoundCloudDownloadFailure.INVALID_RESPONSE
                    }
                throw SoundCloudDownloadException(reason)
            }
            val url = session.originalDownloadUrl(id)
            return PlaybackResource(
                videoId = trackId,
                url = url.toString(),
                headers = emptyMap(),
                loudnessDb = null,
                expiresAt = null,
                mimeType = soundCloudOriginalMimeType(track.text("original_format")),
                durationSeconds = track.text("duration")?.toLongOrNull()?.div(1000),
                clientName = "SoundCloud",
                profileId = SOUNDCLOUD_DOWNLOAD_PROFILE,
                requireBoundedRange = false,
            )
        } catch (error: ApiFailure) {
            val reason =
                when (error.status) {
                    401 -> SoundCloudDownloadFailure.SIGN_IN
                    403, 404 -> SoundCloudDownloadFailure.ACCESS_DENIED
                    429 -> SoundCloudDownloadFailure.RATE_LIMITED
                    else -> throw error
                }
            throw SoundCloudDownloadException(reason)
        } catch (_: IllegalArgumentException) {
            throw SoundCloudDownloadException(SoundCloudDownloadFailure.INVALID_RESPONSE)
        }
    }

    data class Profile(
        val username: String?,
        val avatar: String?,
        val id: String,
    )

    suspend fun profile(token: String): Profile? = session(token).profile?.also { cacheProfile(token, it) }

    /** The profile last loaded for [token], available without a request. */
    fun cachedProfile(token: String): Profile? {
        val fields = Settings.shared.soundCloudProfile.split('\n')
        if (token.isBlank() || fields.size != 4 || fields[0] != token.hashCode().toString()) return null
        return Profile(fields[2].ifEmpty { null }, fields[3].ifEmpty { null }, fields[1])
    }

    private fun cacheProfile(
        token: String,
        profile: Profile,
    ) {
        val name = profile.username.orEmpty().replace('\n', ' ')
        Settings.shared.soundCloudProfile = listOf(token.hashCode(), profile.id, name, profile.avatar.orEmpty()).joinToString("\n")
    }

    private suspend fun session(token: String): Session {
        check(tokenPattern.matches(token))
        val official = Session(SOUNDCLOUD_PUBLIC_ACCOUNT_API, token)
        val (session, profile) =
            try {
                official to official.get("$SOUNDCLOUD_PUBLIC_ACCOUNT_API/me")
            } catch (error: ApiFailure) {
                if (error.status !in setOf(400, 401, 403, 404)) throw error
                val web = Session(SOUNDCLOUD_WEB_API, token, webClientId = soundCloudAccountWebClientId())
                web to web.get("$SOUNDCLOUD_WEB_API/me")
            }
        val data = profile as? JsonObject ?: error("Invalid SoundCloud profile")
        val userId =
            (data.text("id") ?: data.text("urn")?.removePrefix("soundcloud:users:"))
                ?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: error("Invalid SoundCloud profile")
        val avatar =
            data.text("avatar_url")?.takeIf { value ->
                val url = runCatching { Url(value) }.getOrNull()
                url != null && url.protocol == URLProtocol.HTTPS && url.host.endsWith(".sndcdn.com")
            }
        return Session(session.origin, token, userId, session.webClientId, Profile(data.text("username"), avatar, userId))
    }

    private class Session(
        val origin: String,
        private val token: String,
        val userId: String = "",
        val webClientId: String? = null,
        val profile: Profile? = null,
    ) {
        private val host = Url(origin).host

        fun editableTracks(tracks: List<JsonObject>): Map<String, String> {
            if (origin != SOUNDCLOUD_PUBLIC_ACCOUNT_API) return emptyMap()
            return buildMap {
                for (track in tracks) {
                    val id = soundCloudAccountTrackId(track) ?: continue
                    val key = track.text("permalink_url")?.let { soundCloudId(SoundCloudKind.TRACK, it) } ?: continue
                    put(key, id)
                }
            }
        }

        suspend fun resolveUserId(artistId: String): String {
            val permalink = requireNotNull(soundCloudUrl(artistId, SoundCloudKind.ARTIST))
            val url = URLBuilder(Url("$origin/resolve")).apply { parameters.append("url", permalink) }.build()
            val user = get(url.toString(), followResolveRedirect = true) as? JsonObject
            return user?.let(::soundCloudUserId) ?: error("Invalid SoundCloud profile")
        }

        suspend fun updateFollowing(
            userId: String,
            following: Boolean,
        ) {
            check(origin == SOUNDCLOUD_WEB_API)
            val response = request("$origin/me/followings/$userId", if (following) HttpMethod.Post else HttpMethod.Delete)
            if (!response.status.isSuccess()) throw ApiFailure(response.status.value)
        }

        suspend fun updateLike(
            id: String,
            liked: Boolean,
        ) {
            check(origin == SOUNDCLOUD_PUBLIC_ACCOUNT_API)
            val response = request("$origin/likes/tracks/soundcloud:tracks:$id", if (liked) HttpMethod.Post else HttpMethod.Delete)
            if (!response.status.isSuccess()) throw ApiFailure(response.status.value)
        }

        private suspend fun request(
            url: String,
            verb: HttpMethod = HttpMethod.Get,
        ): HttpResponse {
            val endpoint = Url(url)
            check(endpoint.isHttpsOn(setOf(host)))
            val target =
                URLBuilder(endpoint)
                    .apply {
                        parameters.remove("oauth_token")
                        webClientId?.let { parameters["client_id"] = it }
                    }.build()
            return client.request(target) {
                method = verb
                header(HttpHeaders.Authorization, "OAuth $token")
                header(HttpHeaders.Accept, "application/json")
                if (webClientId != null) header(HttpHeaders.Referrer, "https://soundcloud.com/")
            }
        }

        suspend fun get(
            url: String,
            followResolveRedirect: Boolean = false,
        ): JsonElement {
            val response = request(url)
            if (followResolveRedirect && response.status.value in redirectStatusCodes) {
                val location = response.headers[HttpHeaders.Location] ?: throw ApiFailure(response.status.value)
                val redirect = if (location.startsWith('/') && !location.startsWith("//")) origin + location else location
                return get(redirect)
            }
            if (!response.status.isSuccess()) throw ApiFailure(response.status.value)
            return Json.parseToJsonElement(response.bodyAsText())
        }

        suspend fun originalDownloadUrl(trackId: String): Url {
            val response = request("$origin/tracks/$trackId/download")
            val target =
                when {
                    response.status.value in redirectStatusCodes -> response.headers[HttpHeaders.Location]
                    response.status.isSuccess() -> (Json.parseToJsonElement(response.bodyAsText()) as? JsonObject)?.text("redirectUri")
                    else -> throw ApiFailure(response.status.value)
                }
            // Never follow a CDN redirect using this authenticated client.
            return target?.let(::soundCloudDownloadUrl)
                ?: throw SoundCloudDownloadException(SoundCloudDownloadFailure.INVALID_RESPONSE)
        }

        suspend fun collection(
            path: String,
            maxPages: Int = MAX_PAGES,
        ): List<JsonObject> {
            val items = mutableListOf<JsonObject>()
            val visited = mutableSetOf<String>()
            var next: String? = origin + path
            while (next != null && visited.size < maxPages) {
                check(visited.add(next))
                when (val response = get(next)) {
                    is JsonArray -> {
                        items += response.filterIsInstance<JsonObject>()
                        next = null
                    }

                    is JsonObject -> {
                        val collection = response["collection"] as? JsonArray ?: error("Invalid SoundCloud collection")
                        items += collection.filterIsInstance<JsonObject>()
                        next = response.text("next_href")?.takeUnless(String::isBlank)
                    }

                    else -> {
                        error("Invalid SoundCloud collection")
                    }
                }
            }
            check(maxPages != MAX_PAGES || next == null)
            return items
        }
    }

    class ApiFailure(
        val status: Int,
    ) : Exception("SoundCloud HTTP $status")

    data class AccountPlaylist(
        val id: String,
        val title: String,
        val artwork: String?,
        val trackCount: Int?,
        val item: PlaylistItem?,
    )

    data class PlaylistTracks(
        val songs: List<SongItem>,
        val unavailable: Int,
        val editableIds: Map<String, String>,
    )

    private const val MAX_PAGES = 100
}

const val SOUNDCLOUD_DOWNLOAD_PROFILE = "soundcloud-original"

enum class SoundCloudDownloadFailure {
    SIGN_IN,
    UNAVAILABLE,
    ACCESS_DENIED,
    INVALID_RESPONSE,
    RATE_LIMITED,
}

class SoundCloudDownloadException(
    val reason: SoundCloudDownloadFailure,
) : Exception("SoundCloud download failed: ${reason.name}") {
    val signInRequired: Boolean get() = reason == SoundCloudDownloadFailure.SIGN_IN
}

internal fun soundCloudDownloadTrackId(track: JsonObject): String? {
    if (track.text("kind") != "track" || track.text("downloadable") != "true" || track.text("has_downloads_left") == "false") {
        return null
    }
    return soundCloudAccountTrackId(track)
}

internal fun soundCloudUserId(user: JsonObject): String? =
    (user.text("id") ?: user.text("urn"))
        ?.removePrefix("soundcloud:users:")
        ?.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }

internal fun soundCloudAccountTrackId(track: JsonObject): String? {
    if (track.text("kind")?.let { it != "track" } == true) return null

    fun numericId(value: String) = value.removePrefix("soundcloud:tracks:").takeIf { id -> id.isNotEmpty() && id.all { it in '0'..'9' } }

    val id = track.text("id")?.let { numericId(it) ?: return null }
    val urn = track.text("urn")?.let { numericId(it) ?: return null }
    if (id != null && urn != null && id != urn) return null
    return id ?: urn
}

internal fun soundCloudDownloadUrl(value: String): Url? =
    runCatching { Url(value) }.getOrNull()?.takeIf {
        it.host.endsWith(".sndcdn.com") && it.isHttpsOn(setOf(it.host))
    }

internal fun soundCloudOriginalMimeType(format: String?): String? =
    when (format?.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        "aiff", "aif" -> "audio/aiff"
        else -> null
    }

private fun Url.isHttpsOn(hosts: Set<String>): Boolean =
    protocol == URLProtocol.HTTPS && port == 443 && host in hosts && user == null && password == null

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.objectValue(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.toPlaylist(): SoundCloudAccount.AccountPlaylist? {
    val id = (text("urn") ?: text("id"))?.takeIf(playlistIdPattern::matches) ?: return null
    val title = text("title")?.takeIf(String::isNotBlank) ?: return null
    val artwork = text("artwork_url")
    val trackCount = text("track_count")?.toIntOrNull()
    val item =
        text("permalink_url")
            ?.takeUnless { text("sharing") == "private" }
            ?.let { soundCloudId(SoundCloudKind.PLAYLIST, it) }
            ?.let { playlistId ->
                PlaylistItem(
                    id = playlistId,
                    title = title,
                    thumbnail = artwork,
                    author = objectValue("user")?.text("username"),
                    songCount = trackCount?.toString(),
                )
            }
    return SoundCloudAccount.AccountPlaylist(id, title, artwork, trackCount, item)
}

internal fun JsonObject.toLibrarySong(): SongItem? {
    if (text("sharing") == "private" || text("access") == "blocked" || text("streamable") == "false") return null
    val id = text("permalink_url")?.let { soundCloudId(SoundCloudKind.TRACK, it) } ?: return null
    val title = text("title")?.takeIf(String::isNotBlank) ?: return null
    val artist = objectValue("user")
    return SongItem(
        id = id,
        title = title,
        thumbnail = text("artwork_url") ?: artist?.text("avatar_url"),
        artists =
            listOfNotNull(
                artist?.text("username")?.let { name ->
                    val artistId = artist.text("permalink_url")?.let { soundCloudId(SoundCloudKind.ARTIST, it) }
                    ArtistTiny(artistId, name, artist.text("avatar_url"))
                },
            ),
        album = null,
        // A preview reports its own length as the duration.
        duration = (text("full_duration") ?: text("duration"))?.toLongOrNull()?.div(1000),
    )
}

internal expect suspend fun soundCloudAccountWebClientId(): String
