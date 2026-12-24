package com.metrolist.shared.viewmodels

import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import com.metrolist.innertubex.InnerTube
import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.api.soundCloudUrl
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.backup.isYouTubeVideoId
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.Song
import com.metrolist.shared.db.entities.SpeedDialItem
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.entities.withoutHistoryArtistPlaceholder
import com.metrolist.shared.db.refreshSpeedDialArtwork
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.forgotten_favorites
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.quick_picks
import com.metrolist.shared.generated.resources.this_time_last_year
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.Chip
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.HomePageData
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.MusicSearchSource
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.UserPlaylist
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.artworkExplicitness
import com.metrolist.shared.model.canonicalHomeItemId
import com.metrolist.shared.model.filterPodcastChips
import com.metrolist.shared.model.includes
import com.metrolist.shared.model.isLibrarySection
import com.metrolist.shared.model.isNonMusicalVideo
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.model.isPodcastChip
import com.metrolist.shared.model.mergeAndDeduplicateHomeSections
import com.metrolist.shared.model.toSongItem
import com.metrolist.shared.model.withoutRegionalCharts
import com.metrolist.shared.settings.AiSlopBlocklist
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.HiddenHomeItems
import com.metrolist.shared.settings.HomeContentFilter
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.components.AUTO_PLAYLIST_ICON_LIKED
import com.metrolist.shared.ui.screens.HomeShelfCache
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.utils.getCurrentTimeMillis
import com.metrolist.shared.utils.withArtworkCacheRevision
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.TimeSource

private const val HOME_CHIP_FRESHNESS_MS = 120_000L
private const val HOME_CHIP_CACHE_SIZE = 6
private const val HOME_LOG_TAG = "HomeViewModel"

private const val HOME_SNAPSHOT_SECTIONS = 8
private const val HOME_SNAPSHOT_ITEMS = 24

private const val SIMILAR_SEEDS = 3
private const val SIMILAR_SONGS = 30

private const val YEAR_AGO_MS = 365L * 24 * 60 * 60 * 1000
private const val YEAR_AGO_SPREAD_MS = 15L * 24 * 60 * 60 * 1000

internal fun HomeViewModel.HomeUiState.startupSnapshot(): HomeViewModel.HomeUiState {
    fun List<HomeSection>.bounded() = take(HOME_SNAPSHOT_SECTIONS).map { it.copy(items = it.items.take(HOME_SNAPSHOT_ITEMS)) }
    return copy(
        data = data?.bounded(),
        discoverySections = discoverySections.bounded(),
        sections = sections.ifEmpty { uncategorizedHomeSections(data.orEmpty()) }.bounded(),
        // A continuation from the full feed would skip shelves omitted from this startup snapshot.
        continuation = null,
        trending = trending.take(HOME_SNAPSHOT_ITEMS),
        albumCharts = albumCharts.take(HOME_SNAPSHOT_ITEMS),
        quickPicks = quickPicks.take(HOME_SNAPSHOT_ITEMS),
        speedDialItems =
            speedDialItems.filter { it.id in speedDialPinnedIds } +
                speedDialItems.filterNot { it.id in speedDialPinnedIds }.take(HOME_SNAPSHOT_ITEMS),
        newReleases = newReleases.take(HOME_SNAPSHOT_ITEMS),
        keepListening = keepListening.take(HOME_SNAPSHOT_ITEMS),
        forgottenFavorites = forgottenFavorites.take(HOME_SNAPSHOT_ITEMS),
        communityPlaylist = communityPlaylist.take(HOME_SNAPSHOT_ITEMS),
        moodsAndGenres = moodsAndGenres.take(HOME_SNAPSHOT_ITEMS),
        recentlyPlayed = recentlyPlayed.take(HOME_SNAPSHOT_ITEMS),
        recapPlaylists = recapPlaylists.take(HOME_SNAPSHOT_ITEMS),
        podcasts = podcasts.take(HOME_SNAPSHOT_ITEMS),
        similarRecommendations =
            similarRecommendations.take(HOME_SNAPSHOT_SECTIONS).map {
                it.copy(items = it.items.take(HOME_SNAPSHOT_ITEMS))
            },
    )
}

internal val homeCacheJson =
    Json {
        ignoreUnknownKeys = true
        classDiscriminator = "_type"
    }

internal fun HomeViewModel.HomeUiState.asOfflineSnapshot(): HomeViewModel.HomeUiState =
    copy(
        isLoading = false,
        isRefreshing = false,
        isRevalidating = false,
        isContentLoading = false,
        isLoadingMore = false,
        error = null,
    )

internal fun HomeViewModel.HomeUiState.loadingChip(chip: Chip): HomeViewModel.HomeUiState =
    pendingHomeChipContent(this, chip).copy(isLoading = true)

internal fun List<ArtistTiny>.withFallbackMetadata(fallback: List<ArtistTiny>): List<ArtistTiny> {
    val fallbackArtists = fallback.associateBy { it.name }
    return ifEmpty { fallback }.map { artist ->
        val fallbackArtist = fallbackArtists[artist.name]
        artist.copy(
            id = artist.id.withoutHistoryArtistPlaceholder() ?: fallbackArtist?.id.withoutHistoryArtistPlaceholder(),
            thumbnail = artist.thumbnail ?: fallbackArtist?.thumbnail,
        )
    }
}

internal fun SongItem.withFallbackMetadata(fallback: SongItem?): SongItem {
    val mergedArtists = artists.withFallbackMetadata(fallback?.artists.orEmpty())
    if (fallback == null) return if (mergedArtists == artists) this else copy(artists = mergedArtists)
    val mergedAlbum =
        album?.let { current ->
            fallback.album?.let { stored ->
                val sameAlbum = current.name.isBlank() || current.name == stored.name
                current.copy(
                    id = current.id?.takeIf { it.isNotBlank() } ?: stored.id.takeIf { sameAlbum },
                    name = current.name.ifBlank { stored.name },
                )
            } ?: current
        } ?: fallback.album
    return copy(
        thumbnail = thumbnail?.takeIf { it.isNotBlank() } ?: fallback.thumbnail,
        artists = mergedArtists,
        album = mergedAlbum,
        duration = duration?.takeIf { it > 0 } ?: fallback.duration,
        isExplicit = isExplicit || fallback.isExplicit,
        endpointParams = endpointParams ?: fallback.endpointParams,
        libraryAddToken = libraryAddToken ?: fallback.libraryAddToken,
        libraryRemoveToken = libraryRemoveToken ?: fallback.libraryRemoveToken,
        musicVideoType = musicVideoType ?: fallback.musicVideoType,
        isUploaded = isUploaded || fallback.isUploaded,
        isLocal = isLocal || fallback.isLocal,
        uploadEntityId = uploadEntityId ?: fallback.uploadEntityId,
        playlistSetVideoId = playlistSetVideoId ?: fallback.playlistSetVideoId,
        podcastId = podcastId ?: fallback.podcastId,
        year = year ?: fallback.year,
        customTitle = customTitle ?: fallback.customTitle,
        customArtist = customArtist ?: fallback.customArtist,
        canonicalTitle = canonicalTitle ?: fallback.canonicalTitle,
        canonicalArtists = canonicalArtists ?: fallback.canonicalArtists,
        explicitness = if (isExplicit || fallback.isExplicit) true else artworkExplicitness ?: fallback.artworkExplicitness,
    )
}

internal suspend fun <T> homeRequestResult(request: suspend () -> T): Result<T> =
    withContext(Dispatchers.Default) {
        try {
            Result.success(request())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

class HomeViewModel(
    private val database: MusicDatabase,
    private val scope: CoroutineScope,
    private val httpClient: HttpClient = GlobalYouTube.client,
    var likedSongsName: String,
) {
    val shelfCache = HomeShelfCache()

    private val _uiState =
        MutableStateFlow(
            HomeUiState(isLoading = true, isRestoringCache = true, speedDialSurprisePinned = Settings.shared.speedDialSurprisePinned),
        )

    private val integrationRefresh = MutableStateFlow(0)
    private val personalHome = GlobalYouTube.usesSoundCloud

    private val online = PlaybackNetworkStateStore.state.map { it.connected }.distinctUntilChanged()
    private val catalog = snapshotFlow { Settings.shared.mobileMusicSearchSource }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val integrationHomeSections =
        combine(
            snapshotFlow {
                val source = Settings.shared.mobileMusicSearchSource
                ProviderHomeAccount(
                    source = source,
                    spotifyGeneration =
                        if (source.includes(MusicSearchSource.SPOTIFY) && Settings.shared.spotifyHomeEnabled &&
                            Settings.shared.spotifySession.isNotBlank()
                        ) {
                            spotifyAccount.generation
                        } else {
                            null
                        },
                    soundCloudToken = if (source.includes(MusicSearchSource.SOUNDCLOUD)) Settings.shared.soundCloudSession else null,
                    soundCloudRevision = if (source.includes(MusicSearchSource.SOUNDCLOUD)) SoundCloudAccount.libraryRevision else 0L,
                )
            },
            GlobalYouTube.innerTube.sessionFlow
                .map(InnerTube.SessionSnapshot::homeSessionIdentity)
                .distinctUntilChanged(),
            online,
            integrationRefresh,
        ) { account, _, connected, _ -> account to connected }
            .transformLatest { (account, connected) ->
                emit(account.source to emptyList<HomeSection>())
                if (!personalHome || !connected) return@transformLatest
                val sections =
                    supervisorScope {
                        accountShelfLoaders(
                            repository = GlobalYouTubeRepository.instance,
                            source = account.source,
                            soundCloudToken = account.soundCloudToken,
                            spotify = account.spotifyGeneration != null,
                        ).map { load -> async { loadHomeRequest(load) } }
                            .mapNotNull { it.await() }
                    }
                emit(account.source to sections)
            }

    // A data class so that snapshotFlow only emits, and reloads the shelves, when a value changes.
    private data class ProviderHomeAccount(
        val source: MusicSearchSource,
        val spotifyGeneration: Long?,
        val soundCloudToken: String?,
        val soundCloudRevision: Long,
    )

    private suspend fun <T : Any> loadHomeRequest(load: suspend () -> T?): T? =
        withTimeoutOrNull(20_000) {
            try {
                homeRequestResult(load).getOrNull()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            }
        }

    // Shelves drawn from local listening history, which the account feed does not offer.
    private val historyShelves =
        Clock.System.now().toEpochMilliseconds().let { now ->
            combine(
                database.dao().mostPlayedSongs(
                    fromTimeStamp = now - YEAR_AGO_MS - YEAR_AGO_SPREAD_MS,
                    limit = 20,
                    toTimeStamp = now - YEAR_AGO_MS + YEAR_AGO_SPREAD_MS,
                ),
                database.dao().forgottenFavorites(),
                ::Pair,
            )
        }

    private val listeningHabits =
        combine(database.recentSongPlays(), SongLikeState.likedSongsFlow, database::listeningHabitSongs)
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .shareIn(scope, SharingStarted.Lazily, replay = 1)

    @Volatile private var similarSongsBySeed: Map<String, List<SongItem>> = emptyMap()

    // Radio of the listener's strongest songs, so suggestions follow their taste rather than a chart.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val similarSongs =
        combine(catalog, listeningHabits, SongLikeState.likedSongsFlow, online) { source, habits, likes, connected ->
            if (!personalHome || !connected || source == MusicSearchSource.SPOTIFY) return@combine emptyList<String>()
            (habits.map { (song, _) -> song } + likes)
                .filter { !it.isLocal && belongsToCatalog(it, source, emptySet()) }
                .distinctBy { song -> song.artists.firstOrNull()?.name ?: song.id }
                .take(SIMILAR_SEEDS)
                .map(SongItem::id)
        }.distinctUntilChanged()
            .transformLatest { seeds ->
                fun loaded() = interleave(seeds.map { similarSongsBySeed[it].orEmpty() }).distinctBy(SongItem::id).take(SIMILAR_SONGS)
                emit(loaded())
                val missing = seeds.filterNot(similarSongsBySeed::containsKey)
                if (missing.isEmpty()) return@transformLatest
                val songs =
                    supervisorScope {
                        missing
                            .map { seed ->
                                async {
                                    loadHomeRequest { GlobalYouTubeRepository.instance.startRadio(seed) }
                                        ?.filterNot { it.id == seed || it.isNonMusicalVideo }
                                        ?.let { seed to it }
                                }
                            }.mapNotNull { it.await() }
                    }
                similarSongsBySeed = similarSongsBySeed.filterKeys(seeds::contains) + songs
                emit(loaded())
            }

    @Volatile private var discoveryByProvider: Map<DiscoveryKey, List<HomeSection>> = emptyMap()

    // What each catalog offers everyone. It gives a new listener songs to start with before there is any history.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val discoveryHomeSections =
        combine(
            catalog,
            GlobalYouTube.innerTube.sessionFlow
                .map { session -> session.cookie to session.dataSyncId }
                .distinctUntilChanged(),
            online,
            integrationRefresh,
        ) { source, account, connected, _ -> Triple(source, account.hashCode(), connected) }
            .flatMapLatest { (source, account, connected) ->
                val keys =
                    listOf(MusicSearchSource.YOUTUBE_MUSIC, MusicSearchSource.SOUNDCLOUD)
                        .filter { personalHome && source != MusicSearchSource.SPOTIFY && source.includes(it) }
                        .map { DiscoveryKey(it, account) }
                if (keys.isEmpty()) return@flatMapLatest flowOf(DiscoveryState(source))
                combine(keys.map { discoveryFlow(it, connected) }) { providers ->
                    DiscoveryState(
                        source = source,
                        sections = interleave(providers.map { it.sections }),
                        isLoading = providers.any { it.isLoading },
                    )
                }
            }

    private fun discoveryFlow(
        key: DiscoveryKey,
        connected: Boolean,
    ) = flow {
        val previous = discoveryByProvider[key].orEmpty()
        emit(DiscoveryState(key.provider, previous, isLoading = connected))
        if (!connected) return@flow
        val sections =
            loadHomeRequest {
                val repository = GlobalYouTubeRepository.instance
                if (key.provider == MusicSearchSource.YOUTUBE_MUSIC) {
                    repository.youtubeDiscoverySections()
                } else {
                    repository.getHomePageData().sections
                }
            }?.takeIf { it.isNotEmpty() }
        if (sections != null) discoveryByProvider = discoveryByProvider.filterKeys { it.provider != key.provider } + (key to sections)
        emit(DiscoveryState(key.provider, sections ?: previous))
    }

    private data class DiscoveryKey(
        val provider: MusicSearchSource,
        val account: Int,
    )

    private data class DiscoveryState(
        val source: MusicSearchSource,
        val sections: List<HomeSection> = emptyList(),
        val isLoading: Boolean = false,
    )

    private val personalHomeState =
        combine(
            catalog,
            combine(database.dao().recentlyPlayedSongs(100), listeningHabits, similarSongs, ::Triple),
            SongLikeState.likedSongsFlow,
            combine(integrationHomeSections, discoveryHomeSections, ::Pair),
            historyShelves,
        ) { source, (recent, habits, similar), likes, (providerSections, discovery), (yearAgo, forgotten) ->
            val accountShelves = providerSections.second.takeIf { providerSections.first == source }.orEmpty()
            val spotifySongIds =
                if (source == MusicSearchSource.SPOTIFY) {
                    accountShelves.flatMap(HomeSection::items).filterIsInstance<SongItem>().mapTo(mutableSetOf(), SongItem::id)
                } else {
                    emptySet()
                }
            val recentSongs = recent.map { it.toSongItem() }.filter { belongsToCatalog(it, source, spotifySongIds) }.take(20)
            val habitSongs = habits.filter { (song, _) -> belongsToCatalog(song, source, spotifySongIds) }
            val knownIds = (recentSongs + habitSongs.map { (song, _) -> song }).mapTo(mutableSetOf(), SongItem::id)
            val newSongs = similar.filter { it.id !in knownIds && belongsToCatalog(it, source, spotifySongIds) }
            val accountLikedIds = accountShelves.flatMap(HomeSection::items).mapTo(mutableSetOf(), YTItem::id)
            val localLikes =
                likes
                    .filter { it.id !in accountLikedIds && belongsToCatalog(it, source, spotifySongIds) }
                    .take(20)
            val libraryShelves =
                accountShelves +
                    listOfNotNull(
                        localLikes.takeIf { it.isNotEmpty() }?.let {
                            HomeSection(getString(Res.string.liked_songs), it, isPersonal = true)
                        },
                    ) +
                    listOf(
                        Res.string.forgotten_favorites to forgotten,
                        Res.string.this_time_last_year to yearAgo,
                    ).mapNotNull { (title, history) ->
                        val songs = history.map { it.toSongItem() }.filter { belongsToCatalog(it, source, spotifySongIds) }.take(20)
                        songs.takeIf { it.isNotEmpty() }?.let { HomeSection(getString(title), it, isPersonal = true) }
                    }
            val similarShelf =
                newSongs.takeIf { it.isNotEmpty() }?.let { HomeSection(getString(Res.string.quick_picks), it, isPersonal = true) }
            val discoveryShelves = discovery.sections.takeIf { discovery.source == source }.orEmpty()
            val libraryItems = libraryShelves.map(HomeSection::items)
            PersonalHomeState(
                source = source,
                recent = recentSongs,
                sections = mergeShelvesByTitle(listOfNotNull(similarShelf) + libraryShelves + discoveryShelves),
                spotifySongIds = spotifySongIds,
                speedDial =
                    smartSpeedDialRecommendations(
                        habits = habitSongs.map { (song, _) -> song },
                        collections = habitCollections(habitSongs) + interleave(libraryItems).filterNot { it is SongItem },
                        fresh =
                            listOf(
                                newSongs,
                                interleave(libraryItems).filterIsInstance<SongItem>(),
                                interleave(discoveryShelves.map(HomeSection::items)),
                            ),
                    ).filterNot { it.isPodcast || (it is SongItem && it.isNonMusicalVideo) },
                isLoading = discovery.isLoading,
            )
        }

    val uiState: StateFlow<HomeUiState> =
        combine(
            _uiState,
            database
                .dao()
                .albumsLikedByCreateDateAsc()
                .map { albums -> albums.mapTo(mutableSetOf()) { it.album.id } }
                .distinctUntilChanged(),
            snapshotFlow { Settings.shared.hiddenHomeItemsJson }.map { HomeContentFilter(HiddenHomeItems.all()) },
            personalHomeState,
        ) { state, savedAlbumIds, homeFilter, personal ->
            val visible =
                if (personalHome) {
                    val pinned =
                        state.speedDialItems.filter {
                            it.id in state.speedDialPinnedIds && belongsToCatalog(it, personal.source, personal.spotifySongIds)
                        }
                    state.copy(
                        // The first launch has nothing of its own to show until a catalog answers.
                        isLoading = state.isLoading || (personal.isLoading && personal.sections.isEmpty() && personal.recent.isEmpty()),
                        data = personal.sections,
                        discoverySections = emptyList(),
                        sections = personal.sections,
                        recentlyPlayed = personal.recent,
                        speedDialItems = mergeSpeedDialItems(pinned, personal.speedDial),
                        speedDialPinnedIds = pinned.map(YTItem::id),
                        chips = emptyList(),
                        chipFeeds = emptyList(),
                        selectedChip = null,
                        continuation = null,
                        trending = emptyList(),
                        albumCharts = emptyList(),
                        quickPicks = emptyList(),
                        newReleases = emptyList(),
                        keepListening = emptyList(),
                        forgottenFavorites = emptyList(),
                        communityPlaylist = emptyList(),
                        moodsAndGenres = emptyList(),
                        recapPlaylists = emptyList(),
                        podcasts = emptyList(),
                        similarRecommendations = emptyList(),
                    )
                } else {
                    state.copy(
                        sections = state.sections.withLibraryMusicAlbumsOnly(savedAlbumIds),
                        chipFeeds =
                            state.chipFeeds.map {
                                it.copy(sections = homeFilter.filterSections(it.sections.withLibraryMusicAlbumsOnly(savedAlbumIds)))
                            },
                    )
                }
            visible.withoutBlockedContent().withoutHiddenHomeItems(homeFilter)
        }.stateIn(scope, SharingStarted.Eagerly, _uiState.value)

    private data class PersonalHomeState(
        val source: MusicSearchSource,
        val recent: List<SongItem>,
        val sections: List<HomeSection>,
        val spotifySongIds: Set<String>,
        val speedDial: List<YTItem>,
        val isLoading: Boolean,
    )

    @Volatile private var cachedAllContent: HomeUiState? = null

    @Volatile private var cachedSelectedChipContent: HomeUiState? = null

    @Volatile private var chipContentCache: Map<HomeChipKey, HomeUiState> = emptyMap()
    private var chipUpdatedAt: Map<HomeChipKey, Long> = emptyMap()

    @Volatile private var lastKnownLocaleSignature: String =
        GlobalYouTube.innerTube.locale.let { "${it.hl}:${it.gl}" }

    @Volatile private var speedDialRecommendationItems: List<YTItem> = emptyList()
    private var paginationJob: Job? = null
    private var loadJob: Job? = null

    @Volatile private var contentLoadGeneration = 0L

    @Volatile private var latestSpeedDialPins: List<SpeedDialItem> = emptyList()

    @Volatile private var latestSpeedDialItemMetadata: Map<String, YTItem> = emptyMap()
    private var artworkCacheRevision = 0L
    private val initialSpeedDialPins = CompletableDeferred<Unit>()

    private val paginationInProgress = MutableStateFlow(false)
    private val chipFeedPager =
        HomeChipFeedPager(
            loadFirst = { chip ->
                val page = GlobalYouTubeRepository.instance.getHomePageData(chip.params, chip.browseId ?: "FEmusic_home")
                page.copy(sections = prepareChipSections(page.sections))
            },
            loadContinuation = { chip, token ->
                val (sections, next) =
                    GlobalYouTubeRepository.instance.getHomeSectionsContinuation(
                        token,
                        isPersonal = chip.browseId == null || chip.browseId == "FEmusic_home",
                        loadAllPages = false,
                    )
                HomePageData(sections = prepareChipSections(sections), continuation = next)
            },
        )

    init {
        AuthManager().restorePersistedSession()
        val restoreGeneration = contentLoadGeneration
        scope.launch {
            val cacheStart = TimeSource.Monotonic.markNow()
            val restoredState = withContext(Dispatchers.Default) { loadLastHomePage() }
            if (restoredState != null && restoreGeneration == contentLoadGeneration &&
                restoredState.sessionKey == currentHomeCacheSessionKey()
            ) {
                val userPlaylistIds = restoredState.userPlaylists.map { it.id.removePrefix("VL") }.toSet()
                speedDialRecommendationItems =
                    restoredState
                        .speedDialUnpinnedItems()
                        .filterNot { item ->
                            item is PlaylistItem && (item.isEditable || canonicalHomeItemId(item) in userPlaylistIds)
                        }
                latestSpeedDialItemMetadata =
                    restoredState.speedDialItems
                        .associateBy { it.id }
                val restored =
                    restoredState.copy(
                        isLoading = !restoredState.hasHomeFeedContent(),
                        isRefreshing = false,
                        isRevalidating = false,
                        isLoadingMore = false,
                        error = null,
                        speedDialSurprisePinned = Settings.shared.speedDialSurprisePinned,
                    )
                _uiState.value =
                    restored.withoutBlockedContent().let {
                        it.copy(isLoading = !it.hasHomeFeedContent(), isRestoringCache = true)
                    }
                if (restoredState.selectedChip != null) {
                    cachedSelectedChipContent = restored
                } else if (!restoredState.isAllContentPending) {
                    val locale = GlobalYouTube.innerTube.locale
                    lastKnownLocaleSignature = "${locale.hl}:${locale.gl}"
                    cachedAllContent = restored
                }
                scope.launch {
                    val restoredMetadata =
                        database
                            .dao()
                            .getSongsByIds(restoredState.loadedHomeSongs().map { it.id })
                            .associate { it.id to it.toSongItem() }
                    _uiState.update { state ->
                        val hydratedState = state.withLocalSongMetadata(restoredMetadata).withoutBlockedContent()
                        if (hydratedState.selectedChip == null && !hydratedState.isAllContentPending) {
                            val hydratedUserPlaylistIds = hydratedState.userPlaylists.map { it.id.removePrefix("VL") }.toSet()
                            speedDialRecommendationItems =
                                hydratedState
                                    .speedDialUnpinnedItems()
                                    .filterNot { item ->
                                        item is PlaylistItem && (item.isEditable || canonicalHomeItemId(item) in hydratedUserPlaylistIds)
                                    }
                        }
                        hydratedState
                    }
                    cachedAllContent = cachedAllContent?.withLocalSongMetadata(restoredMetadata)
                    cachedSelectedChipContent = cachedSelectedChipContent?.withLocalSongMetadata(restoredMetadata)
                    Logger.d(HOME_LOG_TAG, "cached metadata hydrated songs=${restoredMetadata.size}")
                }
            }

            Logger.d(
                HOME_LOG_TAG,
                "startup cache restored=${restoredState != null} elapsedMs=${cacheStart.elapsedNow().inWholeMilliseconds}",
            )

            scope.launch {
                database.speedDialDao().getAll().collect { pinned ->
                    latestSpeedDialPins = pinned
                    val storedSongs =
                        database
                            .dao()
                            .getSongsByIds(pinned.filter { it.type == "SONG" }.map { it.id })
                            .associate { it.id to it.toSongItem() }
                    latestSpeedDialItemMetadata =
                        pinned
                            .mapNotNull { pin ->
                                val cached = latestSpeedDialItemMetadata[pin.id]
                                val stored = storedSongs[pin.id]
                                val metadata =
                                    if (cached is SongItem && stored != null) {
                                        cached.withFallbackMetadata(stored)
                                    } else if (cached is PlaylistItem) {
                                        cached.copy(thumbnail = pin.thumbnailUrl ?: cached.thumbnail)
                                    } else {
                                        cached ?: stored
                                    }
                                metadata?.let { pin.id to it }
                            }.toMap()
                    Logger.d(
                        HOME_LOG_TAG,
                        "speed dial metadata pins=${pinned.size} hydrated=${latestSpeedDialItemMetadata.size}",
                    )
                    _uiState.update { state ->
                        val withPins =
                            if (shouldApplyGlobalSpeedDialPins(state.selectedChip)) {
                                state.withSpeedDialPins(pinned, speedDialRecommendationItems).withoutBlockedContent()
                            } else {
                                state
                            }
                        withPins.copy(isRestoringCache = false)
                    }
                    if (initialSpeedDialPins.complete(Unit)) {
                        Logger.d(HOME_LOG_TAG, "startup cache ready elapsedMs=${cacheStart.elapsedNow().inWholeMilliseconds}")
                    }
                    cachedAllContent =
                        cachedAllContent?.let { cached ->
                            cached.withSpeedDialPins(pinned, cached.speedDialUnpinnedItems())
                        }
                }
            }

            scope.launch(Dispatchers.Default) {
                val attemptedArtwork = mutableSetOf<String>()
                val artworkRefreshTimes =
                    runCatching { Json.decodeFromString<Map<String, Long>>(Settings.shared.speedDialArtworkRefreshTimes) }
                        .getOrDefault(emptyMap())
                        .toMutableMap()
                combine(
                    database.dao().allPlaylists(),
                    snapshotFlow { Settings.shared.lastLibraryRefreshAccount },
                ) { _, _ -> Unit }.collect {
                    val playlists = fetchUserPlaylists()

                    fun HomeUiState.withLibrarySnapshot(): HomeUiState {
                        val ids = playlists.mapTo(mutableSetOf()) { it.id.removePrefix("VL") }
                        return copy(
                            userPlaylists = playlists,
                            speedDialItems =
                                speedDialItems.filterNot {
                                    it is PlaylistItem && it.id !in speedDialPinnedIds && canonicalHomeItemId(it) in ids
                                },
                        )
                    }
                    val ids = playlists.mapTo(mutableSetOf()) { it.id.removePrefix("VL") }
                    speedDialRecommendationItems =
                        speedDialRecommendationItems.filterNot { it is PlaylistItem && canonicalHomeItemId(it) in ids }
                    _uiState.update { it.withLibrarySnapshot() }
                    cachedAllContent = cachedAllContent?.withLibrarySnapshot()
                    cachedSelectedChipContent = cachedSelectedChipContent?.withLibrarySnapshot()
                    chipContentCache = chipContentCache.mapValues { it.value.withLibrarySnapshot() }
                    val known =
                        playlists
                            .mapNotNull { playlist ->
                                playlist.thumbnailUrl?.let { playlist.id.removePrefix("VL") to it }
                            }.toMap()
                    initialSpeedDialPins.await()
                    database.refreshSpeedDialArtwork(known, artworkRefreshTimes) { id ->
                        if (attemptedArtwork.add(id)) {
                            GlobalYouTubeRepository.instance
                                .getPlaylistPages(id)
                                .first()
                                .sections["header"]
                                ?.filterIsInstance<PlaylistItem>()
                                ?.firstOrNull()
                        } else {
                            null
                        }
                    }
                    Settings.shared.speedDialArtworkRefreshTimes = Json.encodeToString(artworkRefreshTimes)
                }
            }

            scope.launch {
                var filtersNeedRefresh = false
                var previousBlocks = homeFilterIdentity()
                BlockedContent.version.drop(1).collectLatest {
                    val blocks = homeFilterIdentity()
                    filtersNeedRefresh = filtersNeedRefresh || blocks.requiresRefreshAfter(previousBlocks)
                    previousBlocks = blocks
                    val currentState = _uiState.value
                    val selectedChip = currentState.selectedChip
                    val visibleSelectedChip = selectedChip?.takeUnless { Settings.shared.hidePodcasts && it.isPodcastChip }
                    if (selectedChip != visibleSelectedChip) {
                        contentLoadGeneration++
                        cancelPagination()
                        loadJob?.cancel()
                        filtersNeedRefresh = filtersNeedRefresh || cachedAllContent == null
                        cachedSelectedChipContent = null
                        chipContentCache = emptyMap()
                        _uiState.value =
                            (cachedAllContent ?: currentState)
                                .copy(selectedChip = null)
                                .withoutBlockedContent()
                    } else {
                        _uiState.value =
                            homeContentAfterBlockedContentChange(
                                currentState = currentState,
                                cachedAllContent = cachedAllContent,
                                cachedSelectedChipContent = cachedSelectedChipContent,
                            )
                    }
                    if (!filtersNeedRefresh) return@collectLatest
                    chipContentCache = emptyMap()
                    chipUpdatedAt = emptyMap()
                    delay(150)
                    filtersNeedRefresh = false
                    loadHomeData(
                        params = visibleSelectedChip?.params,
                        browseId = visibleSelectedChip?.browseId ?: "FEmusic_home",
                        isRefresh = true,
                    )
                }
            }

            scope.launch {
                var previousSession: HomeSessionIdentity? = null
                GlobalYouTube.innerTube.sessionFlow
                    .map(InnerTube.SessionSnapshot::homeSessionIdentity)
                    .distinctUntilChanged()
                    .collect { session ->
                        if (previousSession != null) {
                            chipContentCache = emptyMap()
                            chipUpdatedAt = emptyMap()
                            cachedAllContent = null
                            cachedSelectedChipContent = null
                            speedDialRecommendationItems = emptyList()
                            latestSpeedDialItemMetadata = emptyMap()
                            Settings.shared.lastHomePageJson = ""
                            _uiState.value = HomeUiState(isLoading = true)
                        }
                        previousSession = session
                        val selectedChip = _uiState.value.selectedChip?.takeUnless { Settings.shared.hidePodcasts && it.isPodcastChip }
                        loadHomeData(
                            params = selectedChip?.params,
                            browseId = selectedChip?.browseId ?: "FEmusic_home",
                            isRefresh = true,
                        )
                    }
            }

            scope.launch {
                PlaybackNetworkStateStore.state
                    .map { it.connected }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { connected ->
                        if (connected) {
                            val selectedChip = _uiState.value.selectedChip?.takeUnless { Settings.shared.hidePodcasts && it.isPodcastChip }
                            loadHomeData(
                                params = selectedChip?.params,
                                browseId = selectedChip?.browseId ?: "FEmusic_home",
                                isRefresh = true,
                            )
                        } else {
                            contentLoadGeneration++
                            cancelPagination()
                            loadJob?.cancel()
                            _uiState.update(HomeUiState::asOfflineSnapshot)
                        }
                    }
            }

            scope.launch {
                GlobalYouTube.regionApplied
                    .map { "${it.hl}:${it.gl}" }
                    .distinctUntilChanged()
                    .collect { signature ->
                        if (signature != lastKnownLocaleSignature) {
                            invalidateCacheForLocaleChange()
                        }
                    }
            }
        }
    }

    private fun loadHomeData(
        params: String? = null,
        browseId: String = "FEmusic_home",
        isRefresh: Boolean = false,
        onComplete: () -> Unit = {},
    ) {
        val generation = ++contentLoadGeneration
        val sessionKey = currentHomeCacheSessionKey()
        cancelPagination()
        cachedAllContent = cachedAllContent?.withoutChipFeeds()
        _uiState.update { it.withoutChipFeeds().copy(isRefreshing = isRefresh, loadMoreError = false) }
        loadJob?.cancel()
        loadJob =
            scope.launch(Dispatchers.Default) {
                if (!PlaybackNetworkStateStore.current.connected) {
                    _uiState.update(HomeUiState::asOfflineSnapshot)
                    scope.launch { onComplete() }
                    return@launch
                }
                _uiState.update { state ->
                    state.copy(
                        isLoading = state.isContentLoading || !state.hasHomeFeedContent(),
                        isRefreshing = isRefresh,
                        isRevalidating = !isRefresh && !state.isContentLoading && !state.hasNoHomeContent(),
                        error = null,
                        isLoadingMore = false,
                    )
                }

                supervisorScope {
                    try {
                        val isFiltered = isFilteredHome(params, browseId)
                        val homePageDataDeferred =
                            async {
                                homeRequestResult {
                                    if (personalHome) HomePageData() else GlobalYouTubeRepository.instance.getHomePageData(params, browseId)
                                }
                            }
                        val authenticatedSpeedDialSectionsDeferred =
                            async {
                                if (personalHome || isFiltered) {
                                    Result.success(emptyList<HomeSection>())
                                } else {
                                    homeRequestResult { authenticatedSpeedDialSections(params, browseId) }
                                }
                            }
                        val signedIn = AuthManager().isLoggedIn
                        val exploreSectionsDeferred =
                            async {
                                homeRequestResult {
                                    if (!personalHome && !isFiltered && !signedIn) {
                                        GlobalYouTubeRepository.instance
                                            .getHomePageData(browseId = "FEmusic_explore")
                                            .sections
                                    } else {
                                        emptyList()
                                    }
                                }
                            }
                        val quickPicksDeferred = async { if (isFiltered) emptyList() else database.dao().quickPicks().first() }
                        val forgottenFavoritesDeferred =
                            async { if (isFiltered) emptyList() else database.dao().forgottenFavorites().first() }
                        val keepListeningDeferred =
                            async {
                                if (isFiltered) {
                                    emptyList()
                                } else {
                                    database
                                        .dao()
                                        .mostPlayedSongs(
                                            fromTimeStamp = getCurrentTimeMillis() - 86400000L * 30L,
                                            limit = 20,
                                        ).first()
                                }
                            }
                        val homePageData = homePageDataDeferred.await().getOrThrow()
                        val exploreSections = exploreSectionsDeferred.await().getOrDefault(emptyList())
                        val youtubeMusicEditorialPlaylists =
                            (
                                findSectionsByBrowseId(exploreSections, "FEmusic_community")
                                    .flatMap { it.items.filterIsInstance<PlaylistItem>() }
                                    .ifEmpty {
                                        findSectionsByBrowseId(homePageData.sections, "FEmusic_community")
                                            .flatMap { it.items.filterIsInstance<PlaylistItem>() }
                                    }
                            ).distinctBy { it.id }
                        val userPlaylists = fetchUserPlaylists()
                        val localQuickPicks = quickPicksDeferred.await().map { it.toSongItem() }
                        val localForgottenFavorites = forgottenFavoritesDeferred.await().map { it.toSongItem() }
                        val localKeepListening = keepListeningDeferred.await().map { it.toSongItem() }
                        initialSpeedDialPins.await()
                        val localSpeedDial = latestSpeedDialPins

                        val rawHomeSections = homePageData.sections.withoutRegionalCharts(signedIn)
                        val rawSpeedDialSections =
                            authenticatedSpeedDialSectionsDeferred.await().getOrDefault(emptyList()).ifEmpty { rawHomeSections }
                        val localSongMetadata =
                            loadLocalSongMetadata(
                                sections = rawHomeSections + exploreSections + rawSpeedDialSections,
                                fallbackSongs = localQuickPicks + localForgottenFavorites + localKeepListening,
                            )
                        if (generation != contentLoadGeneration ||
                            sessionKey != currentHomeCacheSessionKey()
                        ) {
                            return@supervisorScope
                        }
                        val homeSections = rawHomeSections.withLocalSongMetadata(localSongMetadata)
                        val discoverySections =
                            exploreSections
                                .withLocalSongMetadata(localSongMetadata)
                                .withoutNonMusicalVideos()
                        val rawCombined =
                            (homeSections + discoverySections)
                                .withoutNonMusicalVideos()
                        val userPlaylistIds = userPlaylists.map { it.id.removePrefix("VL") }.toSet()
                        val sections = mergeAndDeduplicateHomeSections(rawCombined, userPlaylistIds)

                        val apiQuickPicks = findSectionSongs(sections, "FEmusic_quickpicks")
                        val apiKeepListening = findSectionSongs(sections, "FEmusic_listen_again")
                        val apiForgottenFavorites = findSectionSongs(sections, "FEmusic_forgotten_favorites")

                        val quickPicks = personalizedSection(apiQuickPicks, localQuickPicks, isFiltered).distinctBy(::canonicalHomeItemId)
                        val keepListening =
                            personalizedSection(
                                apiKeepListening,
                                localKeepListening,
                                isFiltered,
                            ).distinctBy(::canonicalHomeItemId)
                        val forgottenFavorites =
                            personalizedSection(
                                apiForgottenFavorites,
                                localForgottenFavorites,
                                isFiltered,
                            ).distinctBy(::canonicalHomeItemId)

                        val speedDialSections =
                            rawSpeedDialSections
                                .withLocalSongMetadata(localSongMetadata)
                                .withoutNonMusicalVideos()
                                .filterNot { it.isLibrarySection(userPlaylistIds) }
                        Logger.d(
                            HOME_LOG_TAG,
                            "metadata merge localSongs=${localSongMetadata.size} homeSections=${homeSections.size} " +
                                "speedDialSections=${speedDialSections.size}",
                        )
                        val speedDialRecommendations =
                            if (isFiltered) {
                                emptyList()
                            } else {
                                speedDialRecommendations(
                                    quickPicks = findSectionSongs(speedDialSections, "FEmusic_quickpicks"),
                                    otherShelves =
                                        speedDialSections
                                            .filterNot { it.browseId?.startsWith("FEmusic_quickpicks") == true }
                                            .map { it.items },
                                    localFallback = localKeepListening + localQuickPicks,
                                    excludedPlaylistIds = userPlaylistIds,
                                )
                            }
                        val speedDialItems =
                            buildSpeedDialItems(
                                pinned = if (isFiltered) emptyList() else localSpeedDial,
                                recommendations = speedDialRecommendations,
                            )
                        if (generation != contentLoadGeneration ||
                            sessionKey != currentHomeCacheSessionKey()
                        ) {
                            return@supervisorScope
                        }
                        if (!isFiltered) speedDialRecommendationItems = speedDialRecommendations

                        val loadingMoods = sections.needsHomeMoodsFallback(signedIn, isFiltered, homePageData.continuation)
                        val loadedState =
                            _uiState.value.copy(
                                contentLocaleSignature = currentContentLocaleSignature(),
                                sessionKey = sessionKey,
                                data = sections,
                                discoverySections = discoverySections,
                                isLoading = false,
                                isRefreshing = false,
                                isRevalidating = false,
                                isContentLoading = false,
                                isAllContentPending = isFiltered && _uiState.value.isAllContentPending,
                                isLoadingMore = loadingMoods,
                                chips = homeChipsForSelection(homePageData.chips, _uiState.value.selectedChip),
                                continuation = homePageData.continuation,
                                trending =
                                    findSectionsByBrowseId(sections, "FEmusic_charts")
                                        .flatMap { it.items.filterIsInstance<SongItem>() }
                                        .distinctBy(::canonicalHomeItemId),
                                albumCharts =
                                    findSectionsByBrowseId(sections, "FEmusic_charts")
                                        .flatMap { it.items.filterIsInstance<AlbumItem>() }
                                        .distinctBy(::canonicalHomeItemId),
                                quickPicks = quickPicks,
                                newReleases = newReleasesFrom(sections).distinctBy(::canonicalHomeItemId),
                                keepListening = keepListening,
                                forgottenFavorites = forgottenFavorites,
                                speedDialItems = speedDialItems.distinctBy(::canonicalHomeItemId),
                                speedDialPinnedIds = if (isFiltered) emptyList() else localSpeedDial.map { it.id },
                                communityPlaylist = youtubeMusicEditorialPlaylists.distinctBy(::canonicalHomeItemId),
                                moodsAndGenres = findMoodsAndGenresByBrowseId(sections),
                                podcasts =
                                    findSectionsByBrowseId(sections, "FEmusic_immersive")
                                        .flatMap { it.items.filterIsInstance<PodcastItem>() }
                                        .distinctBy(::canonicalHomeItemId),
                                similarRecommendations = findSimilarRecommendations(sections),
                                recapPlaylists =
                                    findSectionsByBrowseId(sections, "FEmusic_listening_review")
                                        .flatMap { it.items.filterIsInstance<PlaylistItem>() }
                                        .distinctBy(::canonicalHomeItemId),
                                userPlaylists = userPlaylists,
                                sections = uncategorizedHomeSections(sections),
                                recentlyPlayed = emptyList(),
                            )
                        if (loadingMoods) paginationInProgress.value = true
                        try {
                            _uiState.value = loadedState.withoutBlockedContent()
                            if (isFiltered) {
                                cachedSelectedChipContent = loadedState
                                loadedState.selectedChip?.let { chip ->
                                    cacheChipContent(chip, loadedState)
                                }
                            } else {
                                cacheAllContentState(loadedState)
                            }
                            saveLastHomePage(loadedState)
                            if (!isFiltered) appendMissingMainFeedMoods(generation)
                        } finally {
                            if (loadingMoods && generation == contentLoadGeneration) {
                                paginationInProgress.value = false
                                _uiState.update { it.copy(isLoadingMore = false) }
                            }
                        }
                        if (!isFiltered) preloadMoreSections()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (generation != contentLoadGeneration ||
                            sessionKey != currentHomeCacheSessionKey()
                        ) {
                            return@supervisorScope
                        }
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isRefreshing = false,
                                isRevalidating = false,
                                isContentLoading = false,
                                isLoadingMore = false,
                                error = e.message,
                            )
                        }
                    } finally {
                        if (generation == contentLoadGeneration) {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    isRevalidating = false,
                                    isContentLoading = false,
                                )
                            }
                        }
                        scope.launch { onComplete() }
                    }
                }
            }
    }

    fun loadMoreSections() {
        val continuation = _uiState.value.continuation
        if (!paginationInProgress.compareAndSet(false, true)) return
        if (continuation == null) {
            val state = _uiState.value
            if (!state.isLoading && !state.isRefreshing && !state.isRestoringCache &&
                !state.isRevalidating && !state.isContentLoading
            ) {
                loadMoreChipSections()
            } else {
                paginationInProgress.value = false
            }
            return
        }
        val generation = contentLoadGeneration
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = false) }

        paginationJob =
            scope.launch(Dispatchers.Default) {
                try {
                    val (newSections, nextContinuation) = GlobalYouTubeRepository.instance.getHomeSectionsContinuation(continuation)
                    if (generation != contentLoadGeneration || _uiState.value.continuation != continuation) return@launch
                    val pageMetadata = loadLocalSongMetadata(newSections)
                    if (generation != contentLoadGeneration || _uiState.value.continuation != continuation) return@launch
                    val hydratedNewSections = newSections.withLocalSongMetadata(pageMetadata)
                    if (isFilteredHome(_uiState.value.selectedChip?.params, _uiState.value.selectedChip?.browseId ?: "FEmusic_home")) {
                        val currentState = _uiState.value
                        val merged =
                            (cachedSelectedChipContent?.takeIf { it.selectedChip == currentState.selectedChip } ?: currentState)
                                .withMergedSections(hydratedNewSections, nextContinuation)
                        cachedSelectedChipContent = merged
                        merged.selectedChip?.let { chip ->
                            chipContentCache =
                                boundedHomeChipCache(chipContentCache, chipCacheKey(chip), merged)
                        }
                        _uiState.value = merged.withoutBlockedContent().copy(isLoadingMore = true)
                    } else {
                        val merged = (cachedAllContent ?: _uiState.value).withMergedSections(hydratedNewSections, nextContinuation)
                        cacheAllContentState(merged)
                        _uiState.value = merged.withoutBlockedContent().copy(isLoadingMore = true)
                        appendMissingMainFeedMoods(generation)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    if (generation == contentLoadGeneration) {
                        _uiState.update { it.copy(isLoadingMore = false, loadMoreError = true) }
                    }
                } finally {
                    if (generation == contentLoadGeneration) {
                        paginationInProgress.value = false
                        _uiState.update { it.copy(isLoadingMore = false) }
                    }
                }
            }
    }

    private fun loadMoreChipSections() {
        val generation = contentLoadGeneration
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = false) }
        paginationJob =
            scope.launch(Dispatchers.Default) {
                try {
                    val state = _uiState.value
                    if (state.homePaginationKey == null) return@launch
                    val page = checkNotNull(chipFeedPager.loadNext(state)) { "An appended Home chip request is still in progress" }
                    if (generation != contentLoadGeneration) return@launch
                    val merged = (cachedAllContent ?: _uiState.value).copy(chipFeeds = page.chipFeeds, usedHomeChips = page.usedHomeChips)
                    cacheAllContentState(merged)
                    _uiState.value = merged.withoutBlockedContent().copy(isLoadingMore = true)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.w(HOME_LOG_TAG, "Failed to load appended Home chip page", error)
                    if (generation == contentLoadGeneration) {
                        _uiState.update { it.copy(loadMoreError = true) }
                    }
                } finally {
                    if (generation == contentLoadGeneration) {
                        paginationInProgress.value = false
                        _uiState.update { it.copy(isLoadingMore = false) }
                    }
                }
            }
    }

    private suspend fun prepareChipSections(sections: List<HomeSection>): List<HomeSection> =
        sections
            .withLocalSongMetadata(loadLocalSongMetadata(sections))
            .withoutRegionalCharts(AuthManager().isLoggedIn)
            .withoutNonMusicalVideos()

    private fun preloadMoreSections() {
        val selectedChip = _uiState.value.selectedChip
        if (isFilteredHome(selectedChip?.params, selectedChip?.browseId ?: "FEmusic_home")) return
        if (!paginationInProgress.compareAndSet(false, true)) return
        val generation = contentLoadGeneration
        val continuation =
            _uiState.value.continuation ?: run {
                paginationInProgress.value = false
                return
            }
        paginationJob?.cancel()
        _uiState.update { it.copy(isLoadingMore = true) }
        paginationJob =
            scope.launch(Dispatchers.Default) {
                try {
                    val (newSections, nextContinuation) =
                        GlobalYouTubeRepository.instance.getHomeSectionsContinuation(continuation)
                    if (generation != contentLoadGeneration || _uiState.value.continuation != continuation) return@launch
                    val pageMetadata = loadLocalSongMetadata(newSections)
                    if (generation != contentLoadGeneration || _uiState.value.continuation != continuation) return@launch
                    val hydratedNewSections = newSections.withLocalSongMetadata(pageMetadata)
                    val merged = (cachedAllContent ?: _uiState.value).withMergedSections(hydratedNewSections, nextContinuation)
                    cacheAllContentState(merged)
                    _uiState.value = merged.withoutBlockedContent().copy(isLoadingMore = true)
                    appendMissingMainFeedMoods(generation)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                } finally {
                    if (generation == contentLoadGeneration) {
                        paginationInProgress.value = false
                        _uiState.update { it.copy(isLoadingMore = false) }
                    }
                }
            }
    }

    private suspend fun appendMissingMainFeedMoods(generation: Long) {
        val chip = _uiState.value.selectedChip
        if (generation != contentLoadGeneration || isFilteredHome(chip?.params, chip?.browseId ?: "FEmusic_home")) return
        val state = cachedAllContent ?: _uiState.value
        val sections = state.data.orEmpty()
        val sessionKey = currentHomeCacheSessionKey()
        val completed =
            sections.appendMissingHomeMoods(
                signedIn = AuthManager().isLoggedIn,
                isFiltered = isFilteredHome(state.selectedChip?.params, state.selectedChip?.browseId ?: "FEmusic_home"),
                continuation = state.continuation,
                loadExplore = { GlobalYouTubeRepository.instance.getHomePageData(browseId = "FEmusic_explore").sections },
            )
        val moods = completed.drop(sections.size)
        if (moods.isEmpty() || generation != contentLoadGeneration ||
            sessionKey != currentHomeCacheSessionKey()
        ) {
            return
        }
        val latest = cachedAllContent ?: _uiState.value
        if (latest.continuation != null || latest.data.orEmpty().any(HomeSection::isMoodAndGenresSection)) return
        val merged = latest.withMergedSections(moods, null)
        cacheAllContentState(merged)
        _uiState.value = merged.withoutBlockedContent().copy(isLoadingMore = _uiState.value.isLoadingMore)
        saveLastHomePage(merged)
    }

    private fun HomeUiState.withMergedSections(
        newSections: List<HomeSection>,
        nextContinuation: String?,
    ): HomeUiState {
        val userPlaylistIds = userPlaylists.map { it.id.removePrefix("VL") }.toSet()
        val allSections =
            mergeAndDeduplicateHomeSections(
                data.orEmpty() + newSections.withoutRegionalCharts(AuthManager().isLoggedIn).withoutNonMusicalVideos(),
                userPlaylistIds,
            )
        val apiQuickPicks = findSectionSongs(allSections, "FEmusic_quickpicks")
        val apiKeepListening = findSectionSongs(allSections, "FEmusic_listen_again")
        val apiForgottenFavorites = findSectionSongs(allSections, "FEmusic_forgotten_favorites")
        return copy(
            data = allSections,
            isLoadingMore = false,
            continuation = nextContinuation,
            sections = uncategorizedHomeSections(allSections),
            similarRecommendations = findSimilarRecommendations(allSections),
            trending =
                findSectionsByBrowseId(allSections, "FEmusic_charts")
                    .flatMap { it.items.filterIsInstance<SongItem>() }
                    .distinctBy(::canonicalHomeItemId),
            albumCharts =
                findSectionsByBrowseId(allSections, "FEmusic_charts")
                    .flatMap { it.items.filterIsInstance<AlbumItem>() }
                    .distinctBy(::canonicalHomeItemId),
            quickPicks = apiQuickPicks.ifEmpty { quickPicks }.distinctBy(::canonicalHomeItemId),
            newReleases = newReleasesFrom(allSections).distinctBy(::canonicalHomeItemId),
            keepListening = apiKeepListening.ifEmpty { keepListening }.distinctBy(::canonicalHomeItemId),
            forgottenFavorites = apiForgottenFavorites.ifEmpty { forgottenFavorites }.distinctBy(::canonicalHomeItemId),
            moodsAndGenres = findMoodsAndGenresByBrowseId(allSections),
            podcasts =
                findSectionsByBrowseId(allSections, "FEmusic_immersive")
                    .flatMap { it.items.filterIsInstance<PodcastItem>() }
                    .distinctBy(::canonicalHomeItemId),
            recapPlaylists =
                findSectionsByBrowseId(allSections, "FEmusic_listening_review")
                    .flatMap { it.items.filterIsInstance<PlaylistItem>() }
                    .distinctBy(::canonicalHomeItemId),
        )
    }

    private fun cacheAllContentState(state: HomeUiState = _uiState.value) {
        if (!isCacheableAllContent(state)) return
        val locale = GlobalYouTube.innerTube.locale
        lastKnownLocaleSignature = "${locale.hl}:${locale.gl}"
        cachedAllContent =
            state.copy(
                isLoading = false,
                isRefreshing = false,
                isRevalidating = false,
                isContentLoading = false,
                isLoadingMore = false,
                error = null,
                selectedChip = null,
            )
    }

    private fun cancelPagination() {
        paginationJob?.cancel()
        paginationJob = null
        paginationInProgress.value = false
        chipFeedPager.reset()
    }

    private suspend fun loadLocalSongMetadata(
        sections: List<HomeSection>,
        fallbackSongs: List<SongItem> = emptyList(),
    ): Map<String, SongItem> {
        val sectionSongIds =
            sections
                .flatMap(HomeSection::items)
                .filterIsInstance<SongItem>()
                .map(SongItem::id)
                .filter(String::isNotBlank)
                .distinct()
        val storedSongs = database.dao().getSongsByIds(sectionSongIds).map(Song::toSongItem)
        Logger.d(
            HOME_LOG_TAG,
            "metadata lookup sectionSongs=${sectionSongIds.size} stored=${storedSongs.size} " +
                "fallback=${fallbackSongs.size}",
        )
        return (fallbackSongs + storedSongs).associateBy(SongItem::id)
    }

    private fun List<YTItem>.withSongMetadata(localSongs: Map<String, SongItem>): List<YTItem> =
        map { item -> if (item is SongItem) item.withFallbackMetadata(localSongs[item.id]) else item }

    private fun List<HomeSection>.withLocalSongMetadata(localSongs: Map<String, SongItem>): List<HomeSection> =
        map { section -> section.copy(items = section.items.withSongMetadata(localSongs)) }

    private fun HomeUiState.withLocalSongMetadata(localSongs: Map<String, SongItem>): HomeUiState =
        copy(
            data = data?.withLocalSongMetadata(localSongs),
            trending = trending.map { it.withFallbackMetadata(localSongs[it.id]) },
            quickPicks = quickPicks.map { it.withFallbackMetadata(localSongs[it.id]) },
            keepListening = keepListening.map { it.withFallbackMetadata(localSongs[it.id]) },
            forgottenFavorites = forgottenFavorites.map { it.withFallbackMetadata(localSongs[it.id]) },
            speedDialItems = speedDialItems.withSongMetadata(localSongs),
            similarRecommendations =
                similarRecommendations.map { recommendation ->
                    recommendation.copy(items = recommendation.items.withSongMetadata(localSongs))
                },
            sections = sections.withLocalSongMetadata(localSongs),
            chipFeeds = chipFeeds.map { it.copy(sections = it.sections.withLocalSongMetadata(localSongs)) },
        )

    private fun List<HomeSection>.withoutNonMusicalVideos(): List<HomeSection> =
        mapNotNull { section ->
            val filtered = section.items.filterNot { it is SongItem && it.isNonMusicalVideo }
            section.copy(items = filtered).takeIf { filtered.isNotEmpty() }
        }

    private suspend fun fetchUserPlaylists(): List<UserPlaylist> {
        val playlists = mutableListOf<UserPlaylist>()
        val likedSongsCount = database.dao().likedSongsCount().first()
        val localPlaylists =
            try {
                database.dao().allPlaylists().first()
            } catch (_: Exception) {
                emptyList()
            }

        playlists.add(
            UserPlaylist(
                id = "liked",
                name = likedSongsName,
                thumbnailUrl = AUTO_PLAYLIST_ICON_LIKED,
                songCount = likedSongsCount,
                isAutoPlaylist = true,
            ),
        )
        val ids = mutableSetOf("liked")
        val currentAccount = libraryAccountKey(Settings.shared.dataSyncId, Settings.shared.accountEmail, Settings.shared.innerTubeAuthUser)
        val snapshotMatchesAccount = Settings.shared.lastLibraryRefreshAccount == currentAccount
        localPlaylists
            .filter { it.isLocal || (snapshotMatchesAccount && it.bookmarkedAt != null) }
            .filter {
                it.id != "LM" &&
                    it.browseId?.canonicalPlaylistId() != "LM"
            }.forEach { playlist ->
                val remoteId = playlist.browseId ?: playlist.id
                if (ids.add(remoteId.canonicalPlaylistId())) {
                    playlists.add(
                        UserPlaylist(
                            id = remoteId,
                            name = playlist.name,
                            thumbnailUrl = playlist.thumbnailUrl,
                            songCount = playlist.remoteSongCount,
                            author = null,
                            isAutoPlaylist = playlist.remoteSongCount == null,
                        ),
                    )
                }
            }

        return playlists
    }

    private fun String.canonicalPlaylistId(): String = removePrefix("VL")

    fun refresh(onComplete: () -> Unit) {
        integrationRefresh.update { it + 1 }
        chipContentCache = emptyMap()
        val selectedChip = _uiState.value.selectedChip?.takeUnless { Settings.shared.hidePodcasts && it.isPodcastChip }
        loadHomeData(
            params = selectedChip?.params,
            browseId = selectedChip?.browseId ?: "FEmusic_home",
            isRefresh = true,
            onComplete = onComplete,
        )
    }

    fun invalidateCacheForLocaleChange() {
        val locale = GlobalYouTube.innerTube.locale
        lastKnownLocaleSignature = "${locale.hl}:${locale.gl}"
        cachedAllContent = null
        cachedSelectedChipContent = null
        chipContentCache = emptyMap()
        Settings.shared.lastHomePageJson = ""
        val selectedChip = _uiState.value.selectedChip?.takeUnless { Settings.shared.hidePodcasts && it.isPodcastChip }
        loadHomeData(
            params = selectedChip?.params,
            browseId = selectedChip?.browseId ?: "FEmusic_home",
            isRefresh = true,
        )
    }

    private fun restoreAllContent() {
        cachedSelectedChipContent = null
        contentLoadGeneration++
        cancelPagination()
        loadJob?.cancel()
        cachedAllContent = cachedAllContent?.withoutChipFeeds()
        val locale = GlobalYouTube.innerTube.locale
        val currentSignature = "${locale.hl}:${locale.gl}"
        val cached = cachedAllContent?.takeIf { lastKnownLocaleSignature == currentSignature }
        if (cached != null) {
            val restored =
                homeContentForAllSelection(_uiState.value, cached).copy(
                    isLoading = false,
                    isRefreshing = false,
                    isRevalidating = false,
                    isContentLoading = false,
                    isLoadingMore = false,
                    error = null,
                )
            val userPlaylistIds = restored.userPlaylists.map { it.id.removePrefix("VL") }.toSet()
            speedDialRecommendationItems =
                restored
                    .speedDialUnpinnedItems()
                    .filterNot { item ->
                        item is PlaylistItem && (item.isEditable || canonicalHomeItemId(item) in userPlaylistIds)
                    }
            _uiState.value = restored.withoutBlockedContent()
            saveLastHomePage(restored)
        } else {
            cachedAllContent = null
            lastKnownLocaleSignature = currentSignature
            _uiState.update {
                homeContentForAllSelection(it, cachedAllContent).copy(
                    isContentLoading = true,
                    error = null,
                )
            }
            loadHomeData()
        }
    }

    fun toggleChip(chip: Chip?) {
        if (chip?.isPodcastChip == true && Settings.shared.hidePodcasts) return
        val currentState = _uiState.value
        val currentChip = currentState.selectedChip
        val params = chip?.params

        val shouldRestoreAll =
            chip == null ||
                chip == currentChip ||
                (params == null && chip.browseId == null)

        if (shouldRestoreAll) {
            restoreAllContent()
            return
        }

        if (currentChip == null) {
            cacheAllContentState()
        }

        contentLoadGeneration++
        cancelPagination()
        loadJob?.cancel()
        cachedAllContent = cachedAllContent?.withoutChipFeeds()
        val chipKey = chipCacheKey(chip)
        val cachedChipContent = chipContentCache[chipKey]
        if (cachedChipContent != null) {
            cachedSelectedChipContent = cachedChipContent
            _uiState.value =
                cachedChipContent
                    .copy(
                        selectedChip = chip,
                        chips = homeChipsForSelection(cachedChipContent.chips, chip),
                        isLoading = false,
                        isRefreshing = false,
                        isRevalidating = false,
                        isContentLoading = false,
                        isLoadingMore = false,
                        error = null,
                    ).withoutBlockedContent()
            chipContentCache = (chipContentCache - chipKey) + (chipKey to cachedChipContent)
            if (isFreshHomeChip(chipUpdatedAt[chipKey], getCurrentTimeMillis())) return
        } else {
            cachedSelectedChipContent = null
            _uiState.update { it.loadingChip(chip) }
        }
        loadHomeData(
            params = chip.params,
            browseId = chip.browseId ?: "FEmusic_home",
        )
    }

    private fun cacheChipContent(
        chip: Chip,
        state: HomeUiState,
    ) {
        val key = chipCacheKey(chip)
        chipContentCache = boundedHomeChipCache(chipContentCache, key, state)
        chipUpdatedAt = chipUpdatedAt.filterKeys { it in chipContentCache } + (key to getCurrentTimeMillis())
    }

    private fun chipCacheKey(chip: Chip): HomeChipKey =
        HomeChipKey(
            currentContentLocaleSignature(),
            GlobalYouTube.innerTube.sessionSnapshot().homeSessionIdentity(),
            chip.browseId,
            chip.params,
        )

    fun pinSpeedDialItem(item: YTItem) {
        latestSpeedDialItemMetadata += item.id to item
        scope.launch {
            database.speedDialDao().pin(SpeedDialItem.fromYTItem(item))
        }
    }

    fun unpinSpeedDialItem(id: String) {
        scope.launch { database.speedDialDao().unpin(id) }
    }

    fun moveSpeedDialItemEarlier(id: String) {
        scope.launch { database.speedDialDao().moveEarlier(id) }
    }

    fun moveSpeedDialItemLater(id: String) {
        scope.launch { database.speedDialDao().moveLater(id) }
    }

    fun setSpeedDialSurprisePinned(pinned: Boolean) {
        Settings.shared.speedDialSurprisePinned = pinned
        _uiState.update { it.copy(speedDialSurprisePinned = pinned) }
        cachedAllContent = cachedAllContent?.copy(speedDialSurprisePinned = pinned)
    }

    fun updateSongMetadata(song: SongItem) {
        val updated = song.copy(thumbnail = song.thumbnail.withArtworkCacheRevision(++artworkCacheRevision))
        latestSpeedDialItemMetadata += updated.id to updated
        speedDialRecommendationItems = speedDialRecommendationItems.withUpdatedSongItems(updated)
        _uiState.update { it.withUpdatedSongMetadata(updated) }
        cachedAllContent = cachedAllContent?.withUpdatedSongMetadata(updated)
        cachedSelectedChipContent = cachedSelectedChipContent?.withUpdatedSongMetadata(updated)
        chipContentCache = chipContentCache.mapValues { it.value.withUpdatedSongMetadata(updated) }
        saveLastHomePage(homeContentForCurrentSelection(_uiState.value, cachedAllContent, cachedSelectedChipContent))
    }

    private fun loadLastHomePage(): HomeUiState? {
        val saved = Settings.shared.lastHomePageJson
        if (saved.isBlank()) return null
        return try {
            homeCacheJson
                .decodeFromString<HomeUiState>(saved)
                .let {
                    cachedHomeStateForSession(
                        it,
                        currentContentLocaleSignature(),
                        currentHomeCacheSessionKey(),
                    )
                }?.startupSnapshot()
                ?.normalizeCachedSections()
                ?.let { it.copy(chips = homeChipsForSelection(it.chips, it.selectedChip)) }
        } catch (_: Exception) {
            null
        }
    }

    private fun HomeUiState.normalizeCachedSections(): HomeUiState {
        val cachedSections = data ?: return this
        val apiQuickPicks = findSectionSongs(cachedSections, "FEmusic_quickpicks")
        val apiKeepListening = findSectionSongs(cachedSections, "FEmusic_listen_again")
        val apiForgottenFavorites = findSectionSongs(cachedSections, "FEmusic_forgotten_favorites")
        return copy(
            trending =
                findSectionsByBrowseId(cachedSections, "FEmusic_charts")
                    .flatMap { it.items.filterIsInstance<SongItem>() }
                    .ifEmpty { trending },
            albumCharts =
                findSectionsByBrowseId(cachedSections, "FEmusic_charts")
                    .flatMap { it.items.filterIsInstance<AlbumItem>() }
                    .distinctBy { it.id }
                    .ifEmpty { albumCharts },
            quickPicks = apiQuickPicks.ifEmpty { quickPicks },
            newReleases = newReleasesFrom(cachedSections).ifEmpty { newReleases },
            keepListening = apiKeepListening.ifEmpty { keepListening },
            forgottenFavorites = apiForgottenFavorites.ifEmpty { forgottenFavorites },
            moodsAndGenres = findMoodsAndGenresByBrowseId(cachedSections).ifEmpty { moodsAndGenres },
            podcasts =
                findSectionsByBrowseId(cachedSections, "FEmusic_immersive")
                    .flatMap { it.items.filterIsInstance<PodcastItem>() }
                    .ifEmpty { podcasts },
            similarRecommendations = findSimilarRecommendations(cachedSections).ifEmpty { similarRecommendations },
            recapPlaylists =
                findSectionsByBrowseId(cachedSections, "FEmusic_listening_review")
                    .flatMap { it.items.filterIsInstance<PlaylistItem>() }
                    .ifEmpty { recapPlaylists },
        )
    }

    private fun saveLastHomePage(state: HomeUiState) {
        if (state.hasNoHomeContent() || state.sessionKey != currentHomeCacheSessionKey()) return
        try {
            Settings.shared.lastHomePageJson =
                homeCacheJson.encodeToString(
                    state.startupSnapshot().copy(
                        contentLocaleSignature = currentContentLocaleSignature(),
                        isLoading = false,
                        isRefreshing = false,
                        isRevalidating = false,
                        isContentLoading = false,
                        isLoadingMore = false,
                        error = null,
                    ),
                )
        } catch (_: Exception) {
        }
    }

    private suspend fun authenticatedSpeedDialSections(
        params: String?,
        browseId: String,
    ): List<HomeSection> {
        val repository = GlobalYouTubeRepository.instance
        if (GlobalYouTube.innerTube.useLoginForBrowse || !repository.isYouTubeHistoryAvailable()) return emptyList()
        return repository
            .getHomePageData(
                params = params,
                browseId = browseId,
                setLogin = true,
            ).sections
    }

    private fun buildSpeedDialItems(
        pinned: List<SpeedDialItem>,
        recommendations: List<YTItem>,
    ): List<YTItem> =
        mergeSpeedDialItems(
            pinned =
                enrichSpeedDialPins(
                    pinned = pinned.map { it.toYTItem() },
                    metadata = latestSpeedDialItemMetadata,
                ),
            recommendations = recommendations,
        )

    private fun HomeUiState.speedDialUnpinnedItems(): List<YTItem> = speedDialItems.filterNot { it.id in speedDialPinnedIds }

    private fun HomeUiState.withSpeedDialPins(
        pinned: List<SpeedDialItem>,
        recommendations: List<YTItem>,
    ): HomeUiState =
        copy(
            speedDialItems = buildSpeedDialItems(pinned, recommendations),
            speedDialPinnedIds = pinned.map { it.id },
        )

    private fun findSectionSongs(
        sections: List<HomeSection>,
        browseIdPrefix: String,
    ): List<SongItem> =
        findSectionsByBrowseId(sections, browseIdPrefix)
            .flatMap { section -> section.items.filterIsInstance<SongItem>() }

    private fun findSectionsByBrowseId(
        sections: List<HomeSection>,
        browseIdPrefix: String,
    ): List<HomeSection> =
        sections.filter { section ->
            section.browseId?.startsWith(browseIdPrefix) == true
        }

    private fun findNewReleaseSections(sections: List<HomeSection>): List<HomeSection> =
        sections.filter { section ->
            section.browseId?.startsWith("FEmusic_new_releases") == true &&
                !section.browseId.endsWith("_videos")
        }

    private fun newReleasesFrom(sections: List<HomeSection>): List<AlbumItem> =
        findNewReleaseSections(sections)
            .flatMap { it.items }
            .filterIsInstance<AlbumItem>()
            .distinctBy(::canonicalHomeItemId)

    private fun findMoodsAndGenresByBrowseId(sections: List<HomeSection>): List<Genre> {
        val genreSections = sections.filter(HomeSection::isMoodAndGenresSection)
        return genreSections
            .flatMap { section ->
                section.items.filterIsInstance<BrowseItem>().map { item ->
                    Genre(item.title, item.id, item.thumbnail, item.params)
                }
            }.distinctBy { it.id to it.params }
    }

    private fun findSimilarRecommendations(sections: List<HomeSection>): List<SimilarRecommendation> =
        sections
            .filter { section -> section.browseId?.startsWith("FEmusic_similar") == true }
            .mapNotNull { section ->
                val items = section.items.distinctBy(::canonicalHomeItemId)
                if (items.isEmpty()) return@mapNotNull null
                val source = ArtistItem(section.headerBrowseId.orEmpty(), section.title, section.thumbnail)
                SimilarRecommendation(source, items, section.browseId, section.params, section.subtitle)
            }

    @Serializable
    data class HomeUiState(
        @Transient val isRestoringCache: Boolean = false,
        val data: List<HomeSection>? = null,
        val discoverySections: List<HomeSection> = emptyList(),
        val contentLocaleSignature: String? = null,
        val sessionKey: String? = null,
        val isLoading: Boolean = false,
        val isRefreshing: Boolean = false,
        val isRevalidating: Boolean = false,
        val isContentLoading: Boolean = false,
        val isAllContentPending: Boolean = false,
        val isLoadingMore: Boolean = false,
        val loadMoreError: Boolean = false,
        val error: String? = null,
        val selectedFilter: String? = null,
        val selectedChip: Chip? = null,
        val chips: List<Chip> = emptyList(),
        val continuation: String? = null,
        @Transient val chipFeeds: List<HomeChipFeed> = emptyList(),
        @Transient val usedHomeChips: List<Chip> = emptyList(),
        @Transient val chipFeedGeneration: Long = 0,
        val trending: List<SongItem> = emptyList(),
        val albumCharts: List<AlbumItem> = emptyList(),
        val quickPicks: List<SongItem> = emptyList(),
        val speedDialItems: List<YTItem> = emptyList(),
        val speedDialPinnedIds: List<String> = emptyList(),
        val speedDialSurprisePinned: Boolean = false,
        val newReleases: List<AlbumItem> = emptyList(),
        val keepListening: List<SongItem> = emptyList(),
        val forgottenFavorites: List<SongItem> = emptyList(),
        val communityPlaylist: List<PlaylistItem> = emptyList(),
        val moodsAndGenres: List<Genre> = emptyList(),
        val recentlyPlayed: List<SongItem> = emptyList(),
        val recapPlaylists: List<PlaylistItem> = emptyList(),
        val podcasts: List<PodcastItem> = emptyList(),
        val similarRecommendations: List<SimilarRecommendation> = emptyList(),
        val userPlaylists: List<UserPlaylist> = emptyList(),
        val sections: List<HomeSection> = emptyList(),
    ) {
        fun loadedHomeSongs(): List<SongItem> =
            buildList {
                addAll(quickPicks)
                addAll(trending)
                addAll(keepListening)
                addAll(recentlyPlayed)
                addAll(forgottenFavorites)
                addAll(speedDialItems)
                addAll(sections.flatMap(HomeSection::items))
                addAll(data.orEmpty().flatMap(HomeSection::items))
                addAll(chipFeeds.flatMap { feed -> feed.sections.flatMap(HomeSection::items) })
            }.mapNotNull { item ->
                when (item) {
                    is SongItem -> item
                    is EpisodeItem -> item.toSongItem()
                    else -> null
                }
            }.filterNot { it.isNonMusicalVideo || it.isPodcast }
                .distinctBy(SongItem::id)

        val showLoadingPlaceholder: Boolean
            get() = (isRestoringCache || isLoading || isRefreshing || isContentLoading) && !hasHomeFeedContent()

        fun hasNoHomeContent(): Boolean = chips.isEmpty() && !hasHomeFeedContent()

        fun hasHomeFeedContent(): Boolean =
            trending.isNotEmpty() || albumCharts.isNotEmpty() ||
                data.orEmpty().any { it.items.isNotEmpty() } || discoverySections.any { it.items.isNotEmpty() } ||
                quickPicks.isNotEmpty() || speedDialItems.isNotEmpty() || newReleases.isNotEmpty() ||
                recentlyPlayed.isNotEmpty() || keepListening.isNotEmpty() || forgottenFavorites.isNotEmpty() ||
                communityPlaylist.isNotEmpty() ||
                moodsAndGenres.isNotEmpty() || recapPlaylists.isNotEmpty() || podcasts.isNotEmpty() ||
                similarRecommendations.any { it.items.isNotEmpty() } || sections.any { it.items.isNotEmpty() } ||
                chipFeeds.any { feed -> feed.sections.any { it.items.isNotEmpty() } }
    }

    @Serializable
    data class Genre(
        val name: String,
        val id: String,
        val thumbnail: String? = null,
        val params: String? = null,
    )

    @Serializable
    data class SimilarRecommendation(
        val artist: ArtistItem,
        val items: List<YTItem>,
        val browseId: String? = null,
        val params: String? = null,
        val label: String? = null,
    )
}

internal fun belongsToCatalog(
    item: YTItem,
    source: MusicSearchSource,
    spotifySongIds: Set<String>,
): Boolean =
    when (source) {
        MusicSearchSource.SOUNDCLOUD -> {
            soundCloudUrl(item.id) != null
        }

        MusicSearchSource.YOUTUBE_MUSIC -> {
            item.id !in spotifySongIds &&
                when (item) {
                    is SongItem -> !item.isLocal && isYouTubeVideoId(item.id)
                    is PlaylistItem -> !item.isLocal && soundCloudUrl(item.id) == null
                    is AlbumItem, is ArtistItem -> soundCloudUrl(item.id) == null
                    else -> false
                }
        }

        MusicSearchSource.SPOTIFY -> {
            item is SongItem && item.id in spotifySongIds
        }

        MusicSearchSource.AUTO -> {
            true
        }
    }

/** Joins shelves that several accounts deliver under the same name, such as Playlists. */
internal fun mergeShelvesByTitle(sections: List<HomeSection>): List<HomeSection> =
    sections
        .groupBy { Triple(it.title.trim().lowercase(), it.browseId, it.params) }
        .values
        .map { shelves ->
            shelves.singleOrNull()
                ?: shelves.first().copy(items = interleave(shelves.map(HomeSection::items)).distinctBy(::canonicalHomeItemId))
        }

private fun currentHomeCacheSessionKey(): String =
    if (GlobalYouTube.usesSoundCloud) "personal-library-v1" else GlobalYouTube.innerTube.sessionSnapshot().homeCacheSessionKey()

private fun currentContentLocaleSignature(): String = GlobalYouTube.innerTube.locale.let { "${it.hl}:${it.gl}" }

internal fun cachedHomeStateForSession(
    state: HomeViewModel.HomeUiState,
    contentLocaleSignature: String,
    sessionKey: String,
): HomeViewModel.HomeUiState? = state.takeIf { it.contentLocaleSignature == contentLocaleSignature && it.sessionKey == sessionKey }

internal fun homeContentForCurrentSelection(
    currentState: HomeViewModel.HomeUiState,
    cachedAllContent: HomeViewModel.HomeUiState?,
    cachedSelectedChipContent: HomeViewModel.HomeUiState?,
): HomeViewModel.HomeUiState =
    if (currentState.selectedChip == null) {
        cachedAllContent
    } else {
        cachedSelectedChipContent?.takeIf { it.selectedChip == currentState.selectedChip }
    } ?: currentState

internal fun pendingHomeChipContent(
    currentState: HomeViewModel.HomeUiState,
    chip: Chip,
): HomeViewModel.HomeUiState =
    HomeViewModel.HomeUiState(
        selectedChip = chip,
        chips = homeChipsForSelection(currentState.chips, chip),
        contentLocaleSignature = currentState.contentLocaleSignature,
        userPlaylists = currentState.userPlaylists,
        isContentLoading = true,
    )

internal fun homeContentForAllSelection(
    currentState: HomeViewModel.HomeUiState,
    cachedAllContent: HomeViewModel.HomeUiState?,
): HomeViewModel.HomeUiState =
    (cachedAllContent ?: currentState).copy(
        selectedChip = null,
        isAllContentPending = cachedAllContent == null,
    )

internal fun isCacheableAllContent(state: HomeViewModel.HomeUiState): Boolean =
    !state.isAllContentPending &&
        !isFilteredHome(state.selectedChip?.params, state.selectedChip?.browseId ?: "FEmusic_home")

internal fun homeContentAfterBlockedContentChange(
    currentState: HomeViewModel.HomeUiState,
    cachedAllContent: HomeViewModel.HomeUiState?,
    cachedSelectedChipContent: HomeViewModel.HomeUiState?,
): HomeViewModel.HomeUiState =
    homeContentForCurrentSelection(currentState, cachedAllContent, cachedSelectedChipContent).withoutBlockedContent()

internal fun HomeViewModel.HomeUiState.withoutBlockedContent(): HomeViewModel.HomeUiState {
    val snapshot = BlockedContent.snapshot()
    return copy(
        data = data?.let { BlockedContent.filterSections(it, snapshot) },
        discoverySections = BlockedContent.filterSections(discoverySections, snapshot),
        chips = chips.filterPodcastChips(Settings.shared.hidePodcasts),
        trending = BlockedContent.filterSongs(trending, snapshot),
        albumCharts = BlockedContent.filterItems(albumCharts, snapshot).filterIsInstance<AlbumItem>(),
        quickPicks = BlockedContent.filterSongs(quickPicks, snapshot),
        speedDialItems = BlockedContent.filterItems(speedDialItems, snapshot),
        newReleases = BlockedContent.filterItems(newReleases, snapshot).filterIsInstance<AlbumItem>(),
        keepListening = BlockedContent.filterSongs(keepListening, snapshot),
        forgottenFavorites = BlockedContent.filterSongs(forgottenFavorites, snapshot),
        communityPlaylist = BlockedContent.filterItems(communityPlaylist, snapshot).filterIsInstance<PlaylistItem>(),
        recapPlaylists = BlockedContent.filterItems(recapPlaylists, snapshot).filterIsInstance<PlaylistItem>(),
        podcasts = BlockedContent.filterItems(podcasts, snapshot).filterIsInstance<PodcastItem>(),
        similarRecommendations =
            similarRecommendations.mapNotNull { recommendation ->
                val items = BlockedContent.filterItems(recommendation.items, snapshot)
                if (BlockedContent.isBlocked(recommendation.artist, snapshot) || items.isEmpty()) {
                    null
                } else {
                    recommendation.copy(items = items)
                }
            },
        sections = BlockedContent.filterSections(sections.withLibraryMusicAlbumsOnly(), snapshot),
        chipFeeds =
            chipFeeds.map { feed ->
                if (Settings.shared.hidePodcasts && feed.chip.isPodcastChip) {
                    feed.copy(sections = emptyList(), continuation = null)
                } else {
                    feed.copy(sections = BlockedContent.filterSections(feed.sections.withLibraryMusicAlbumsOnly(), snapshot))
                }
            },
    )
}

internal fun SongItem.withUpdatedMetadata(updated: SongItem): SongItem =
    if (id != updated.id) {
        this
    } else {
        copy(
            title = updated.title.ifBlank { title },
            thumbnail = updated.thumbnail ?: thumbnail,
            artists = updated.artists.ifEmpty { artists },
            album = updated.album ?: album,
            duration = updated.duration?.takeIf { it > 0 } ?: duration,
            isExplicit = updated.isExplicit,
            endpointParams = updated.endpointParams ?: endpointParams,
            libraryAddToken = updated.libraryAddToken ?: libraryAddToken,
            libraryRemoveToken = updated.libraryRemoveToken ?: libraryRemoveToken,
            musicVideoType = updated.musicVideoType ?: musicVideoType,
            year = updated.year ?: year,
            trackNumber = updated.trackNumber ?: trackNumber,
            totalTrackCount = updated.totalTrackCount ?: totalTrackCount,
            genre = updated.genre ?: genre,
            customTitle = updated.customTitle,
            customArtist = updated.customArtist,
            canonicalTitle = updated.canonicalTitle,
            canonicalArtists = updated.canonicalArtists,
            explicitness = updated.artworkExplicitness,
        )
    }

private fun List<YTItem>.withUpdatedSongItems(updated: SongItem): List<YTItem> =
    map { item -> if (item is SongItem) item.withUpdatedMetadata(updated) else item }

private fun List<HomeSection>.withUpdatedSongSections(updated: SongItem): List<HomeSection> =
    map { section -> section.copy(items = section.items.withUpdatedSongItems(updated)) }

internal fun HomeViewModel.HomeUiState.withUpdatedSongMetadata(updated: SongItem): HomeViewModel.HomeUiState =
    copy(
        data = data?.withUpdatedSongSections(updated),
        discoverySections = discoverySections.withUpdatedSongSections(updated),
        trending = trending.map { it.withUpdatedMetadata(updated) },
        quickPicks = quickPicks.map { it.withUpdatedMetadata(updated) },
        speedDialItems = speedDialItems.withUpdatedSongItems(updated),
        keepListening = keepListening.map { it.withUpdatedMetadata(updated) },
        forgottenFavorites = forgottenFavorites.map { it.withUpdatedMetadata(updated) },
        recentlyPlayed = recentlyPlayed.map { it.withUpdatedMetadata(updated) },
        similarRecommendations =
            similarRecommendations.map { recommendation ->
                recommendation.copy(items = recommendation.items.withUpdatedSongItems(updated))
            },
        sections = sections.withUpdatedSongSections(updated),
        chipFeeds = chipFeeds.map { it.copy(sections = it.sections.withUpdatedSongSections(updated)) },
    )

internal data class HomeSessionIdentity(
    val cookie: String?,
    val visitorData: String?,
    val dataSyncId: String?,
    val authUser: String,
    val useLoginForBrowse: Boolean,
    val regionOverrideActive: Boolean,
)

internal fun InnerTube.SessionSnapshot.homeSessionIdentity(): HomeSessionIdentity =
    HomeSessionIdentity(
        cookie = cookie,
        visitorData = visitorData.takeUnless { regionOverrideActive },
        dataSyncId = dataSyncId,
        authUser = authUser,
        useLoginForBrowse = useLoginForBrowse,
        regionOverrideActive = regionOverrideActive,
    )

internal fun shouldApplyGlobalSpeedDialPins(selectedChip: Chip?): Boolean = selectedChip == null

internal fun homeChipsForSelection(
    chips: List<Chip>,
    selectedChip: Chip?,
): List<Chip> =
    chips.map { chip ->
        if (chip.title == selectedChip?.title) selectedChip else chip
    }

internal fun isFilteredHome(
    params: String?,
    browseId: String,
): Boolean = params != null || browseId != "FEmusic_home"

internal fun HomeSection.isMoodAndGenresSection(): Boolean =
    browseId?.startsWith("FEmusic_moods_and_genres") == true && items.any { it is BrowseItem }

internal fun List<HomeSection>.withLibraryMusicAlbumsOnly(savedAlbumIds: Set<String>? = null): List<HomeSection> =
    mapNotNull { section ->
        if (section.browseId?.startsWith("FEmusic_library") == true) {
            val isPodcastShelf =
                section.browseId.startsWith("FEmusic_library_non_music_audio") || section.browseId.startsWith("FEmusic_library_podcast")
            val items =
                section.items.filter {
                    if (isPodcastShelf) it.isPodcast else it is AlbumItem && (savedAlbumIds == null || it.id in savedAlbumIds)
                }
            section.copy(items = items).takeIf { items.isNotEmpty() }
        } else {
            section
        }
    }

fun uncategorizedHomeSections(sections: List<HomeSection>): List<HomeSection> =
    sections.withLibraryMusicAlbumsOnly().mapNotNull { section ->
        val remainingItems =
            when {
                section.browseId?.startsWith("FEmusic_charts") == true -> {
                    section.items.filterNot { it is SongItem }
                }

                section.browseId?.startsWith("FEmusic_new_releases") == true -> {
                    section.items.filterNot { it is AlbumItem }
                }

                section.browseId?.startsWith("FEmusic_listening_review") == true -> {
                    section.items.filterNot { it is PlaylistItem }
                }

                section.browseId?.startsWith("FEmusic_immersive") == true -> {
                    section.items.filterNot { it is PodcastItem }
                }

                section.browseId?.startsWith("FEmusic_community") == true -> {
                    section.items.filterNot { it is PlaylistItem }
                }

                section.isMoodAndGenresSection() -> {
                    section.items.filterNot { it is BrowseItem }
                }

                section.browseId?.startsWith("FEmusic_quickpicks") == true ||
                    section.browseId?.startsWith("FEmusic_listen_again") == true ||
                    section.browseId?.startsWith("FEmusic_forgotten_favorites") == true -> {
                    section.items.filterNot { it is SongItem }
                }

                section.browseId?.startsWith("FEmusic_similar") == true -> {
                    emptyList()
                }

                else -> {
                    section.items
                }
            }
        val uniqueItems = remainingItems.distinctBy(::canonicalHomeItemId)
        section.copy(items = uniqueItems).takeIf { uniqueItems.isNotEmpty() }
    }

internal data class HomeFilterIdentity(
    val songs: Set<String>,
    val artists: Set<String>,
    val settings: List<Boolean>,
    val minimumDuration: Long = 0L,
    val aiArtists: Set<String> = emptySet(),
) {
    fun requiresRefreshAfter(previous: HomeFilterIdentity): Boolean =
        !songs.containsAll(previous.songs) || !artists.containsAll(previous.artists) ||
            settings.zip(previous.settings).any { (current, old) -> old && !current } ||
            minimumDuration < previous.minimumDuration || !aiArtists.containsAll(previous.aiArtists)
}

private fun homeFilterIdentity() =
    HomeFilterIdentity(
        songs = BlockedContent.songIds(),
        artists = BlockedContent.artists().mapTo(mutableSetOf()) { "${it.id}:${it.name}" },
        settings =
            Settings.shared.run {
                listOf(explicitOnly, hideExplicit && !explicitOnly, hideVideoSongs, hideNonMusicalVideos, hidePodcasts)
            },
        minimumDuration = Settings.shared.run { if (hideShortSongs) minimumSongDurationSeconds.toLong() else 0L },
        aiArtists = Settings.shared.run { if (blockAiSlopArtists) AiSlopBlocklist.parse(aiSlopBlocklistCache) else emptySet() },
    )

internal fun <K, T> boundedHomeChipCache(
    cache: Map<K, T>,
    key: K,
    value: T,
): Map<K, T> =
    ((cache - key) + (key to value))
        .entries
        .toList()
        .takeLast(HOME_CHIP_CACHE_SIZE)
        .associate { it.toPair() }

internal fun isFreshHomeChip(
    updatedAt: Long?,
    now: Long,
): Boolean = updatedAt != null && now - updatedAt in 0 until HOME_CHIP_FRESHNESS_MS

private data class HomeChipKey(
    val locale: String,
    val session: HomeSessionIdentity,
    val browseId: String?,
    val params: String?,
)

internal fun InnerTube.SessionSnapshot.homeCacheSessionKey(): String =
    Base64.encode(
        DeviceCrypto.sha256(
            Json
                .encodeToString(
                    listOf(
                        cookie,
                        visitorData.takeUnless {
                            regionOverrideActive
                        },
                        dataSyncId,
                        authUser,
                        useLoginForBrowse.toString(),
                        regionOverrideActive.toString(),
                    ),
                ).encodeToByteArray(),
        ),
    )

internal fun HomeViewModel.HomeUiState.withoutHiddenHomeItems(filter: HomeContentFilter): HomeViewModel.HomeUiState =
    copy(
        data = data?.let(filter::filterSections),
        discoverySections = filter.filterSections(discoverySections),
        trending = filter.filterItems(trending),
        albumCharts = filter.filterItems(albumCharts),
        quickPicks = filter.filterItems(quickPicks),
        speedDialItems = speedDialItems.filter { it.id in speedDialPinnedIds || !filter.hides(it) },
        newReleases = filter.filterItems(newReleases),
        keepListening = filter.filterItems(keepListening),
        forgottenFavorites = filter.filterItems(forgottenFavorites),
        recentlyPlayed = filter.filterItems(recentlyPlayed),
        communityPlaylist = filter.filterItems(communityPlaylist),
        recapPlaylists = filter.filterItems(recapPlaylists),
        podcasts = filter.filterItems(podcasts),
        similarRecommendations =
            similarRecommendations.mapNotNull { recommendation ->
                val items = filter.filterItems(recommendation.items)
                if (filter.hides(recommendation.artist) || items.isEmpty()) null else recommendation.copy(items = items)
            },
        sections = filter.filterSections(sections),
    )
