package com.metrolist.shared.viewmodels

import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.daos.SongPlay
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.MusicSearchSource
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.includes
import com.metrolist.shared.model.isNonMusicalVideo
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.SongLikeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock

private const val HABIT_WINDOW_MS = 90L * 24 * 60 * 60 * 1000
private const val HABIT_PLAY_LIMIT = 3000
private const val HABIT_SONG_LIMIT = 100
private const val ACCOUNT_SHELF_SIZE = 20

// Android Auto shows a spinner until the list is complete, so a slow account must not hold up the rest.
private const val MIX_REQUEST_TIMEOUT_MS = 8_000L

internal fun MusicDatabase.recentSongPlays() =
    dao().songPlaysSince(Clock.System.now().toEpochMilliseconds() - HABIT_WINDOW_MS, HABIT_PLAY_LIMIT)

internal suspend fun MusicDatabase.listeningHabitSongs(
    plays: List<SongPlay>,
    likes: List<SongItem>,
): List<Pair<SongItem, Double>> {
    val habits =
        rankListeningHabits(
            plays = plays,
            likedIds = likes.mapTo(hashSetOf(), SongItem::id),
            now = Clock.System.now().toEpochMilliseconds(),
            timeZone = TimeZone.currentSystemDefault(),
        ).take(HABIT_SONG_LIMIT)
    val songs = dao().getSongsByIds(habits.map(ListeningHabit::songId)).associateBy { it.song.id }
    return habits
        .mapNotNull { habit -> songs[habit.songId]?.let { it.toSongItem() to habit.score } }
        .filterNot { (song, _) -> song.isPodcast || song.isNonMusicalVideo }
}

/** Likes and playlists from the connected accounts. Each loader is separate so that one failing account keeps the others. */
internal fun accountShelfLoaders(
    repository: YouTubeRepository,
    source: MusicSearchSource,
    soundCloudToken: String?,
    spotify: Boolean,
): List<suspend () -> HomeSection?> =
    buildList<suspend () -> HomeSection?> {
        if (source.includes(MusicSearchSource.YOUTUBE_MUSIC)) {
            add { repository.youtubeLikedHomeSection() }
            add { playlistShelf(repository.youtubeAccountPlaylists()) }
        }
        val token = soundCloudToken.orEmpty()
        if (token.isNotBlank()) {
            add {
                val songs = SoundCloudAccount.likedTracks(token)
                songs.takeIf { it.isNotEmpty() }?.let { HomeSection(getString(Res.string.liked_songs), it, isPersonal = true) }
            }
            add { playlistShelf(SoundCloudAccount.playlists(token).mapNotNull { it.item }) }
        }
        if (spotify) {
            add { repository.spotifyHomeSection() }
            add { repository.spotifyLikedHomeSection() }
        }
    }

private suspend fun playlistShelf(playlists: List<YTItem>): HomeSection? =
    playlists
        .take(ACCOUNT_SHELF_SIZE)
        .takeIf { it.isNotEmpty() }
        ?.let { HomeSection(getString(Res.string.playlists), it, isPersonal = true) }

/**
 * The listener's own music as one list, for hosts without a Home screen such as Android Auto: what they play,
 * like and keep in connected accounts. It is empty until they have played, liked or connected something.
 */
suspend fun personalMix(
    database: MusicDatabase,
    repository: YouTubeRepository,
    online: Boolean,
): List<YTItem> {
    val likes = SongLikeState.likedSongsFlow.value
    val habits = database.listeningHabitSongs(database.recentSongPlays().first(), likes)
    val settings = Settings.shared
    val shelves =
        if (online) {
            loadTogether(
                accountShelfLoaders(
                    repository = repository,
                    source = MusicSearchSource.AUTO,
                    soundCloudToken = settings.soundCloudSession,
                    spotify = settings.spotifyHomeEnabled && settings.spotifySession.isNotBlank(),
                ),
            )
        } else {
            emptyList<HomeSection>()
        }.map(HomeSection::items)
    val accountItems = interleave(shelves)
    return smartSpeedDialRecommendations(
        habits = habits.map { (song, _) -> song },
        // Unlike speed dial, the car is a good place for the listener's own playlists.
        collections =
            habitCollections(habits) +
                accountItems.filterNot { it is SongItem }.map { if (it is PlaylistItem) it.copy(isEditable = false) else it },
        fresh = listOf(likes, accountItems.filterIsInstance<SongItem>()),
    )
}

/** Music for a listener without a mix of their own yet. YouTube Music comes first because it knows the region's music. */
suspend fun starterMix(repository: YouTubeRepository): List<YTItem> {
    if (!repository.usesSoundCloud) {
        return repository
            .getHomePageData()
            .sections
            .flatMap(HomeSection::items)
            .distinctBy(YTItem::id)
    }
    val source = Settings.shared.mobileMusicSearchSource
    val providers =
        buildList<suspend () -> List<HomeSection>> {
            if (source.includes(MusicSearchSource.YOUTUBE_MUSIC)) add { repository.youtubeDiscoverySections() }
            if (source != MusicSearchSource.YOUTUBE_MUSIC) add { repository.getHomePageData().sections }
        }
    return interleave(loadTogether(providers).map { sections -> sections.flatMap(HomeSection::items) }).distinctBy(YTItem::id)
}

/** Playlists of the signed-in YouTube Music account, or null when they could not be loaded. */
suspend fun youtubeAccountPlaylistFolders(repository: YouTubeRepository): List<PlaylistItem>? {
    if (repository.usesSoundCloud) {
        return loadTogether(listOf(suspend { repository.youtubeAccountPlaylists() })).firstOrNull()?.takeIf { it.isNotEmpty() }
    }
    val result = repository.getUserPlaylistsResult()
    return result.items.filterIsInstance<PlaylistItem>().takeIf { result.complete || it.isNotEmpty() }
}

private suspend fun <T : Any> loadTogether(loaders: List<suspend () -> T?>): List<T> =
    supervisorScope {
        loaders
            .map { load ->
                async {
                    withTimeoutOrNull(MIX_REQUEST_TIMEOUT_MS) {
                        try {
                            load()
                        } catch (_: CancellationException) {
                            // A cancelled request inside a live caller is a failed request.
                            currentCoroutineContext().ensureActive()
                            null
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
            }.awaitAll()
            .filterNotNull()
    }
