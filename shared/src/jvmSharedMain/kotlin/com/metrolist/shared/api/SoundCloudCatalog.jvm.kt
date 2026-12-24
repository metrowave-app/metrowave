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
import com.metrolist.shared.network.apiOkHttpClient
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.jetbrains.compose.resources.getString
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchExtractor.NothingFoundException
import org.schabi.newpipe.extractor.services.soundcloud.SoundcloudParsingHelper
import org.schabi.newpipe.extractor.services.soundcloud.linkHandler.SoundcloudSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.Request as OkHttpRequest
import okhttp3.Response as HttpResponse

internal actual fun createSoundCloudCatalog(): SoundCloudCatalog? = SoundCloudCatalog

private val soundCloudWebClient by lazy { apiOkHttpClient().newBuilder().callTimeout(15, TimeUnit.SECONDS).build() }
private val soundCloudClientIds = SoundCloudClientIdInterceptor { fetchSoundCloudClientId(soundCloudWebClient) }

// A replaced client ID adds a few requests to a call, so allow it more time than a single one.
private val soundCloudApiClient by lazy {
    soundCloudWebClient
        .newBuilder()
        .addInterceptor(soundCloudClientIds)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
}

private object SoundCloudDownloader : Downloader() {
    private val client by lazy { soundCloudApiClient }

    override fun execute(request: Request): Response {
        val outgoing =
            OkHttpRequest.Builder().url(request.url()).method(
                request.httpMethod(),
                request.dataToSend()?.toRequestBody(),
            )
        request.headers().forEach { (name, values) -> values.forEach { outgoing.addHeader(name, it) } }
        return client.newCall(outgoing.build()).execute().use { response ->
            if (response.code == 429) throw ReCaptchaException("SoundCloud rate limited the request", request.url())
            val body = response.body.string()
            soundCloudPreviews.remember(body)
            Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                body,
                response.request.url.toString(),
            )
        }
    }
}

actual object SoundCloudCatalog {
    private val service by lazy {
        val locale = Localization.fromLocale(Locale.getDefault())
        NewPipe.init(SoundCloudDownloader, locale, ContentCountry(locale.countryCode))
        ServiceList.SoundCloud
    }

    private val apiClient by lazy { soundCloudApiClient }
    private val links by lazy {
        apiClient
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
    private val trackPages = SoundCloudPageCache<Pair<String, String>, JsonObject>(32, TimeUnit.MINUTES.toNanos(2))
    private val profiles = SoundCloudPageCache<Pair<String, String>, JsonObject>(32, TimeUnit.MINUTES.toNanos(5))
    private val channels = SoundCloudPageCache<Pair<String, String>, ChannelInfo>(24, TimeUnit.MINUTES.toNanos(3))
    private val playlistHandlers = SoundCloudPageCache<Pair<String, String>, ListLinkHandler>(24, TimeUnit.MINUTES.toNanos(5))

    private fun endpoint(path: String): HttpUrl.Builder {
        service // NewPipe owns the public SoundCloud client and must be initialized first.
        return "https://api-v2.soundcloud.com/"
            .toHttpUrl()
            .newBuilder()
            .addPathSegments(path)
            .addQueryParameter("client_id", SoundcloudParsingHelper.clientId())
    }

    internal suspend fun accountWebClientId(): String =
        withContext(Dispatchers.IO) {
            service
            soundCloudClientIds.current(SoundcloudParsingHelper.clientId())
        }

    private suspend fun readObject(url: HttpUrl): JsonObject =
        apiClient.newCall(OkHttpRequest.Builder().url(url).build()).read { response ->
            if (!response.isSuccessful) throw IOException("SoundCloud HTTP ${response.code}")
            Json.parseToJsonElement(response.body.string()).jsonObject
        }

    private suspend fun trackPage(
        id: String,
        refresh: Boolean = false,
    ): JsonObject {
        val url = requireNotNull(soundCloudUrl(id, SoundCloudKind.TRACK))
        return trackPages.get(PlaybackNetworkStateStore.current.scope to url, refresh) {
            readObject(endpoint("resolve").addQueryParameter("url", url).build()).also {
                require(it.text("kind") == "track" && it.number("id") != null)
            }
        }
    }

    private suspend fun channel(id: String): ChannelInfo {
        val url = requireNotNull(soundCloudUrl(id, SoundCloudKind.ARTIST))
        return channels.get(PlaybackNetworkStateStore.current.scope to url) { ChannelInfo.getInfo(service, url) }
    }

    actual suspend fun expandShortLink(url: String): String? =
        withContext(Dispatchers.IO) {
            if (!isSoundCloudShortLink(url)) return@withContext null
            val original = url.toHttpUrl()
            var current = original
            try {
                repeat(4) {
                    val target =
                        links.newCall(OkHttpRequest.Builder().url(current).build()).read {
                            if (it.isRedirect) it.header("Location")?.let(current::resolve) else null
                        } ?: return@withContext null
                    if (parseSoundCloudLink(target.toString()) != null) {
                        return@withContext target
                            .newBuilder()
                            .encodedFragment(
                                target.encodedFragment ?: original.encodedFragment,
                            ).build()
                            .toString()
                    }
                    if (!isSoundCloudShortLink(target.toString())) return@withContext null
                    current = target
                }
            } catch (_: IOException) {
                return@withContext null
            }
            null
        }

    actual suspend fun comments(
        id: String,
        next: String?,
    ): CommentsPage =
        withContext(Dispatchers.IO) {
            val url =
                if (next == null) {
                    val trackId = requireNotNull(trackPage(id).number("id"))
                    endpoint("tracks/$trackId/comments").addQueryParameter("limit", "100").addQueryParameter("threaded", "0").build()
                } else {
                    networkPage(next)
                    next.toHttpUrl()
                }
            readObject(url).let { page ->
                val rows =
                    page.getValue("collection").jsonArray.mapNotNull { element ->
                        val row = element.jsonObject
                        val user = row["user"] as? JsonObject
                        TrackComment(
                            row["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                            user
                                ?.get("username")
                                ?.jsonPrimitive
                                ?.contentOrNull
                                .orEmpty(),
                            user?.get("avatar_url")?.jsonPrimitive?.contentOrNull,
                            row["body"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                            row["timestamp"]?.jsonPrimitive?.longOrNull?.takeIf { it >= 0 },
                            row["created_at"]?.jsonPrimitive?.contentOrNull?.let {
                                runCatching {
                                    Instant
                                        .parse(
                                            it,
                                        ).toEpochMilli()
                                }.getOrNull()
                            },
                        )
                    }
                CommentsPage(rows, page["next_href"]?.jsonPrimitive?.contentOrNull)
            }
        }

    actual fun setLocale(
        language: String,
        country: String,
    ) {
        service
        NewPipe.setPreferredLocalization(Localization(language, country))
        NewPipe.setPreferredContentCountry(ContentCountry(country))
    }

    actual suspend fun home(continuation: String?): HomePageData =
        withContext(Dispatchers.IO) {
            val kiosk = service.kioskList.defaultKioskExtractor
            val title = kiosk.name
            val (items, next) =
                if (continuation == null) {
                    kiosk.fetchPage()
                    val page = kiosk.initialPage
                    page.items to pageUrl(page.nextPage)
                } else {
                    val page = kiosk.getPage(networkPage(continuation))
                    page.items to pageUrl(page.nextPage)
                }
            val tracks = items.filterIsInstance<StreamInfoItem>().mapNotNull(StreamInfoItem::toSong)
            HomePageData(
                sections = listOfNotNull(HomeSection(title, tracks).takeIf { tracks.isNotEmpty() }),
                continuation = next,
            )
        }

    actual suspend fun search(
        query: String,
        filter: SearchFilter?,
        continuation: String?,
    ): SearchResultPage =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext SearchResultPage(emptyList())
            val type =
                when (filter) {
                    null -> SoundcloudSearchQueryHandlerFactory.ALL

                    SearchFilter.SONG -> SoundcloudSearchQueryHandlerFactory.TRACKS

                    SearchFilter.ARTIST, SearchFilter.PROFILE -> SoundcloudSearchQueryHandlerFactory.USERS

                    SearchFilter.ALBUM,
                    SearchFilter.FEATURED_PLAYLIST,
                    SearchFilter.COMMUNITY_PLAYLIST,
                    -> SoundcloudSearchQueryHandlerFactory.PLAYLISTS

                    else -> return@withContext SearchResultPage(emptyList())
                }
            val handler = service.searchQHFactory.fromQuery(query, listOf(type), "")
            val searchHandler =
                if (filter == SearchFilter.ALBUM) {
                    val url =
                        handler.url
                            .toHttpUrl()
                            .newBuilder()
                            .encodedPath("/search/albums")
                            .build()
                            .toString()
                    SearchQueryHandler(url, url, query, handler.contentFilters, handler.sortFilter)
                } else {
                    handler
                }
            val extractor = service.getSearchExtractor(searchHandler)
            val page =
                if (continuation == null) {
                    try {
                        extractor.fetchPage()
                    } catch (_: NothingFoundException) {
                        return@withContext SearchResultPage(emptyList())
                    }
                    extractor.initialPage
                } else {
                    extractor.getPage(networkPage(continuation))
                }
            val items =
                if (filter == SearchFilter.ALBUM) {
                    page.items.filterIsInstance<PlaylistInfoItem>().mapNotNull(PlaylistInfoItem::toAlbum)
                } else {
                    page.items.mapNotNull(InfoItem::toCatalogItem)
                }
            SearchResultPage(items.distinctBy(YTItem::id), pageUrl(page.nextPage))
        }

    actual suspend fun suggestions(query: String): List<String> =
        if (query.isBlank()) emptyList() else withContext(Dispatchers.IO) { service.suggestionExtractor.suggestionList(query) }

    actual suspend fun artist(id: String): ArtistPageResult =
        withContext(Dispatchers.IO) {
            val info = channel(id)
            val tracksRequest = async { artistTrackPage(id) }
            val albumsRequest =
                async {
                    info.loadTab(ChannelTabs.ALBUMS).filterIsInstance<PlaylistInfoItem>().mapNotNull(PlaylistInfoItem::toAlbum)
                }
            val playlistsRequest = async { info.loadTab(ChannelTabs.PLAYLISTS).mapNotNull(InfoItem::toCatalogItem) }
            val spotifyRequest = async { SpotifyPublicAudience.load(info.description) }
            val spotify = spotifyRequest.await()
            val header =
                ArtistItem(
                    id,
                    info.name,
                    info.avatars.artwork(),
                    subscribers = info.subscriberCount.takeIf { it >= 0 }?.toString(),
                    banner = info.banners.artwork(),
                    description = info.description,
                    spotifyArtistUrl = spotify?.url,
                    spotifyMonthlyListeners = spotify?.monthlyListeners,
                    spotifyFollowers = spotify?.followers,
                )
            val tracksTitle = getString(Res.string.top_tracks)
            val albumsTitle = getString(Res.string.albums)
            val playlistsTitle = getString(Res.string.playlists)
            val tracks = tracksRequest.await()
            val albums = albumsRequest.await()
            val playlists = playlistsRequest.await()
            ArtistPageResult(
                sections =
                    buildMap {
                        put("header", listOf(header))
                        if (tracks.songs.isNotEmpty()) put(tracksTitle, tracks.songs)
                        if (albums.isNotEmpty()) put(albumsTitle, albums)
                        if (playlists.isNotEmpty()) put(playlistsTitle, playlists)
                    },
                sectionBrowseIds = mapOf(tracksTitle to ("VLOL$id" to null)),
                sectionContinuations = mapOf(tracksTitle to tracks.continuationFor(id)),
            )
        }

    actual suspend fun artistThumbnail(id: String): String? =
        withContext(Dispatchers.IO) {
            val url = soundCloudUrl(id, SoundCloudKind.ARTIST) ?: return@withContext null
            val profile =
                profiles.get(PlaybackNetworkStateStore.current.scope to url) {
                    readObject(endpoint("resolve").addQueryParameter("url", url).build()).also { require(it.text("kind") == "user") }
                }
            profile.text("avatar_url")?.let { SoundcloudParsingHelper.getAllImagesFromArtworkOrAvatarUrl(it).artwork() }
        }

    actual suspend fun artistTrackPage(
        id: String,
        continuation: String?,
    ): SoundCloudArtistTrackPage =
        withContext(Dispatchers.IO) {
            val handler = channel(id).tab(ChannelTabs.TRACKS) ?: return@withContext SoundCloudArtistTrackPage(emptyList(), null)
            val (items, next) =
                if (continuation == null) {
                    val page = ChannelTabInfo.getInfo(service, handler)
                    page.relatedItems to page.nextPage
                } else {
                    val token = networkPage(continuation)
                    require(continuation.toHttpUrl().encodedPath == "/users/${handler.id}/tracks")
                    val page = ChannelTabInfo.getMoreItems(service, handler, token)
                    page.items to page.nextPage
                }
            SoundCloudArtistTrackPage(items.filterIsInstance<StreamInfoItem>().mapNotNull(StreamInfoItem::toSong), pageUrl(next))
        }

    actual suspend fun artistTracks(id: String): List<SongItem> {
        val songs = mutableListOf<SongItem>()
        val seen = mutableSetOf<String>()
        var next: String? = null
        do {
            currentCoroutineContext().ensureActive()
            val page = artistTrackPage(id, next)
            songs += page.songs
            next = page.next
        } while (next != null && seen.add(next))
        return songs.distinctBy(SongItem::id)
    }

    actual suspend fun playlist(
        id: String,
        continuation: String?,
    ): SoundCloudPlaylistPage =
        withContext(Dispatchers.IO) {
            val url = soundCloudUrl(id, SoundCloudKind.PLAYLIST) ?: requireNotNull(soundCloudUrl(id, SoundCloudKind.ALBUM))
            val handler = playlistHandlers.get(PlaybackNetworkStateStore.current.scope to url) { service.playlistLHFactory.fromUrl(url) }
            val extractor = service.getPlaylistExtractor(handler)
            val page =
                if (continuation == null) {
                    extractor.fetchPage()
                    extractor.initialPage
                } else {
                    val ids = Json.decodeFromString<List<String>>(continuation)
                    require(ids.isNotEmpty() && ids.all { it.matches(playlistTrackId) })
                    extractor.getPage(Page(ids))
                }
            val playlist =
                if (continuation == null) {
                    PlaylistItem(
                        id = id,
                        title = extractor.name,
                        thumbnail = extractor.thumbnails.artwork(),
                        author = extractor.uploaderName,
                        authorId = extractor.uploaderUrl?.let { soundCloudId(SoundCloudKind.ARTIST, it) },
                        authorThumbnail = extractor.uploaderAvatars.artwork(),
                        songCount = extractor.streamCount.takeIf { it >= 0 }?.toString(),
                        description = extractor.description.content,
                    )
                } else {
                    null
                }
            SoundCloudPlaylistPage(
                playlist,
                page.items.mapNotNull(StreamInfoItem::toSong),
                page.nextPage
                    ?.ids
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { Json.encodeToString(it) },
            )
        }

    actual suspend fun track(id: String): SongItem? =
        withContext(Dispatchers.IO) {
            if (soundCloudUrl(id, SoundCloudKind.TRACK) == null) return@withContext null
            val track = trackPage(id)
            val user = track["user"] as? JsonObject
            val avatar = user?.text("avatar_url")?.let { SoundcloudParsingHelper.getAllImagesFromArtworkOrAvatarUrl(it).artwork() }
            SongItem(
                id = id,
                title = requireNotNull(track.text("title")),
                thumbnail =
                    track.text("artwork_url")?.let { SoundcloudParsingHelper.getAllImagesFromArtworkOrAvatarUrl(it).artwork() } ?: avatar,
                artists = uploader(user?.text("username"), user?.text("permalink_url"), avatar),
                album = null,
                duration = track.durationSeconds(),
                isUnavailable = !track.canStream() && !track.isRestricted(),
            )
        }

    actual suspend fun isRestricted(id: String): Boolean =
        withContext(Dispatchers.IO) { soundCloudUrl(id, SoundCloudKind.TRACK) != null && trackPage(id).isRestricted() }

    actual suspend fun trackDetails(id: String): SongWatchInformation? =
        withContext(Dispatchers.IO) {
            if (soundCloudUrl(id, SoundCloudKind.TRACK) == null) return@withContext null
            val track = trackPage(id)
            SongWatchInformation(
                artist = (track["user"] as? JsonObject)?.text("username"),
                likeCount = track.number("likes_count"),
                viewCount = track.number("playback_count"),
                description = track.text("description"),
            )
        }

    actual suspend fun relatedTracks(id: String): List<SongItem> =
        withContext(Dispatchers.IO) {
            if (soundCloudUrl(id, SoundCloudKind.TRACK) == null) return@withContext emptyList()
            val trackId = requireNotNull(trackPage(id).number("id"))
            val collector = StreamInfoItemsCollector(service.serviceId)
            SoundcloudParsingHelper.getStreamsFromApi(collector, endpoint("tracks/$trackId/related").build().toString())
            collector.items.mapNotNull(StreamInfoItem::toSong)
        }

    actual suspend fun stream(
        id: String,
        quality: AudioQuality,
        allowHls: Boolean,
        refresh: Boolean,
        excludedProfiles: Set<String>,
    ): PlaybackResource =
        withContext(Dispatchers.IO) {
            if (soundCloudUrl(id, SoundCloudKind.TRACK) ==
                null
            ) {
                throw StreamResolveException(StreamResolveException.Reason.UNAVAILABLE, "No SoundCloud track.")
            }
            try {
                val page = trackPage(id, refresh)
                if (!page.canStream()) {
                    throw StreamResolveException(
                        StreamResolveException.Reason.UNAVAILABLE,
                        "SoundCloud track unavailable.",
                    )
                }
                var failure: IOException? = null
                for (format in soundCloudFormats(page, quality, allowHls, excludedProfiles)) {
                    currentCoroutineContext().ensureActive()
                    val target = format.url.newBuilder().setQueryParameter("client_id", SoundcloudParsingHelper.clientId())
                    page.text("track_authorization")?.let { target.setQueryParameter("track_authorization", it) }
                    val url =
                        try {
                            readObject(target.build()).text("url")?.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: continue
                        } catch (error: IOException) {
                            failure = error
                            continue
                        }
                    return@withContext PlaybackResource(
                        videoId = id,
                        url = url.toString(),
                        headers = emptyMap(),
                        loudnessDb = null,
                        expiresAt = null,
                        mimeType = if (format.hls) "application/x-mpegURL" else format.mime,
                        bitrate = format.kbps.takeIf { it > 0 }?.times(1000),
                        durationSeconds = page.durationSeconds(),
                        clientName = "SoundCloud",
                        profileId = format.profile,
                        requireBoundedRange = false,
                    )
                }
                failure?.let { throw it }
                throw StreamResolveException(StreamResolveException.Reason.NO_PLAYABLE_STREAM, "No supported SoundCloud audio format.")
            } catch (error: IOException) {
                throw StreamResolveException(StreamResolveException.Reason.NETWORK, "SoundCloud request failed.", error)
            }
        }

    private fun ChannelInfo.tab(name: String): ListLinkHandler? = tabs.firstOrNull { name in it.contentFilters }

    private fun ChannelInfo.loadTab(name: String): List<InfoItem> =
        try {
            tab(name)?.let { ChannelTabInfo.getInfo(service, it).relatedItems }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            emptyList()
        } catch (_: ExtractionException) {
            emptyList()
        }
}

private suspend fun <T> Call.read(decode: (HttpResponse) -> T): T =
    suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) = result.resumeWith(Result.failure(e))

                override fun onResponse(
                    call: Call,
                    response: HttpResponse,
                ) {
                    try {
                        result.resumeWith(Result.success(response.use(decode)))
                    } catch (e: Exception) {
                        result.resumeWith(Result.failure(e))
                    }
                }
            },
        )
    }

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

// A preview reports its own length as the duration.
private fun JsonObject.durationSeconds(): Long? = (number("full_duration") ?: number("duration"))?.takeIf { it > 0 }?.div(1000)

private fun JsonObject.isRestricted(): Boolean = text("policy") == "SNIP" || text("policy") == "BLOCK"

/** Full lengths of preview-only tracks, which NewPipe drops when it reads a track list. */
internal class SoundCloudPreviewDurations(
    private val capacity: Int = 2_000,
) {
    private val seconds = LinkedHashMap<String, Long>()

    fun remember(body: String) {
        if ("\"SNIP\"" !in body) return
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return
        synchronized(seconds) { collect(root) }
    }

    operator fun get(id: String): Long? = synchronized(seconds) { seconds[id] }

    private fun collect(element: JsonElement) {
        when (element) {
            is JsonArray -> {
                element.forEach(::collect)
            }

            is JsonObject -> {
                if (element.text("policy") == "SNIP") {
                    val id = element.text("permalink_url")?.let { soundCloudId(SoundCloudKind.TRACK, it) }
                    val duration = element.durationSeconds()
                    if (id != null && duration != null) {
                        seconds[id] = duration
                        if (seconds.size > capacity) seconds.remove(seconds.keys.first())
                    }
                }
                element.values.forEach(::collect)
            }

            else -> {}
        }
    }
}

private val soundCloudPreviews = SoundCloudPreviewDurations()

internal fun JsonObject.canStream(): Boolean =
    (text("policy") == "ALLOW" || text("policy") == "MONETIZE") && (this["streamable"] as? JsonPrimitive)?.booleanOrNull == true

internal data class SoundCloudFormat(
    val url: HttpUrl,
    val profile: String,
    val mime: String,
    val kbps: Int,
    val hls: Boolean,
)

private val presetBitrate = Regex("""(?:^|_)([0-9]{2,3})k(?:_|$)""")
private val audioTypes = setOf("audio/mp4", "audio/mpeg", "audio/ogg", "audio/aac")

internal fun soundCloudFormats(
    page: JsonObject,
    quality: AudioQuality,
    allowHls: Boolean,
    excluded: Set<String>,
): List<SoundCloudFormat> {
    if (!page.canStream()) return emptyList()
    val entries = (page["media"] as? JsonObject)?.get("transcodings") as? JsonArray ?: return emptyList()
    val formats =
        entries.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val type = row["format"] as? JsonObject ?: return@mapNotNull null
            val protocol = type.text("protocol")
            val hls = protocol == "hls"
            if (protocol != "progressive" && !(allowHls && hls)) return@mapNotNull null
            if ((row["snipped"] as? JsonPrimitive)?.booleanOrNull == true) return@mapNotNull null
            val preset = row.text("preset") ?: return@mapNotNull null
            val mime = type.text("mime_type")?.substringBefore(';')?.takeIf { it in audioTypes } ?: return@mapNotNull null
            val url = row.text("url")?.toHttpUrlOrNull() ?: return@mapNotNull null
            if (!url.isHttps || url.host != "api-v2.soundcloud.com" || url.port != 443 || url.username.isNotEmpty() ||
                url.password.isNotEmpty()
            ) {
                return@mapNotNull null
            }
            val kbps =
                presetBitrate
                    .find(preset)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull() ?: when {
                    preset.startsWith("mp3") -> 128
                    preset.startsWith("opus") -> 64
                    else -> 0
                }
            SoundCloudFormat(url, "$preset/$protocol", mime, kbps, hls)
        }
    return formats.sortedWith(
        compareBy<SoundCloudFormat> { it.profile in excluded || it.profile.substringBefore('/') in excluded }
            .thenBy { quality == AudioQuality.MP4 && it.mime != "audio/mp4" }
            .thenBy { it.kbps == 0 }
            .thenBy { if (quality == AudioQuality.LOW) it.kbps else -it.kbps }
            .thenBy { it.hls },
    )
}

private val playlistTrackId = Regex("[0-9]+")

private fun pageUrl(page: Page?): String? = page?.url?.takeIf(String::isNotBlank)

private fun networkPage(token: String): Page {
    val url = requireNotNull(token.toHttpUrlOrNull())
    require(url.isHttps && url.host == "api-v2.soundcloud.com" && url.port == 443)
    return Page(token)
}

private fun List<Image>?.artwork(): String? = this?.maxByOrNull(Image::getHeight)?.url

private fun uploader(
    name: String?,
    url: String?,
    avatar: String? = null,
): List<ArtistTiny> =
    name
        ?.takeIf(String::isNotBlank)
        ?.let {
            listOf(ArtistTiny(url?.let { soundCloudId(SoundCloudKind.ARTIST, it) }, it, avatar))
        }.orEmpty()

private fun InfoItem.toCatalogItem(): YTItem? =
    when (this) {
        is StreamInfoItem -> {
            toSong()
        }

        is ChannelInfoItem -> {
            soundCloudId(SoundCloudKind.ARTIST, url)?.let {
                ArtistItem(it, name, thumbnails.artwork(), subscribers = subscriberCount.takeIf { it >= 0 }?.toString())
            }
        }

        is PlaylistInfoItem -> {
            soundCloudId(SoundCloudKind.PLAYLIST, url)?.let {
                PlaylistItem(
                    it,
                    name,
                    thumbnails.artwork(),
                    author = uploaderName,
                    authorId = uploaderUrl?.let { authorUrl -> soundCloudId(SoundCloudKind.ARTIST, authorUrl) },
                    songCount = streamCount.takeIf { it >= 0 }?.toString(),
                )
            }
        }

        else -> {
            null
        }
    }

private fun StreamInfoItem.toSong(): SongItem? {
    val id = soundCloudId(SoundCloudKind.TRACK, url) ?: return null
    return SongItem(
        id,
        name,
        thumbnails.artwork(),
        uploader(uploaderName, uploaderUrl, uploaderAvatars.artwork()),
        album = null,
        duration = soundCloudPreviews[id] ?: duration.takeIf { it > 0 },
        isUnavailable = streamType == StreamType.NONE,
    )
}

private fun PlaylistInfoItem.toAlbum(): AlbumItem? =
    soundCloudId(SoundCloudKind.ALBUM, url)?.let {
        AlbumItem(
            it,
            name,
            thumbnails.artwork(),
            uploader(uploaderName, uploaderUrl),
            songCount = streamCount.takeIf { it in 0..Int.MAX_VALUE }?.toInt(),
        )
    }

internal actual suspend fun soundCloudAccountWebClientId(): String = SoundCloudCatalog.accountWebClientId()
