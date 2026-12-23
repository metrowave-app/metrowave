package com.metrolist.shared.providersync

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.api.SoundCloudCatalog
import com.metrolist.shared.api.isSoundCloudShortLink
import com.metrolist.shared.api.playlistSongOccurrences
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.ImportTrackMatch
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.import_provider_spotify
import com.metrolist.shared.generated.resources.import_source_youtube_music
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.music_search_source_soundcloud
import com.metrolist.shared.generated.resources.provider_import_failed
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.ImportProgressState
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.PlaylistImportStatusManager
import com.metrolist.shared.playlistimport.SpotifyUrlPlaylistImporter
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.SpotifyImportManager
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.state.SongLikeState
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

sealed interface SyncStatus {
    data object Running : SyncStatus

    data class Done(
        val added: Int,
        val removed: Int,
    ) : SyncStatus

    data class Failed(
        val reason: SyncFailure,
    ) : SyncStatus
}

enum class SyncFailure { ACCOUNT_CHANGED, REMOTE_EMPTY, NO_MATCHES, OTHER }

private class SyncException(
    val reason: SyncFailure,
) : Exception(reason.name)

private const val SPOTIFY_MATCH_PROVIDER = "spotify_sync"
const val SOUNDCLOUD_LIKES_ID = "likes"
const val YOUTUBE_LIKES_ID = "LM"

/** Mirrors provider playlists into local playlists. It only reads from the provider. */
object ProviderSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val linksLock = SynchronizedObject()
    private val statusState = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, SyncStatus>> = statusState.asStateFlow()

    private val importMutex = Mutex()

    /** Snapshot state read, so composables recompose when links change. */
    val links: List<SyncLink> get() = SyncLinkCodec.decode(Settings.shared.providerSyncLinks)

    /** The songs of the local copy of [link], empty if it has not been created or was deleted. */
    suspend fun localSongs(link: SyncLink): List<SongItem> =
        if (link.liked) {
            val liked = SongLikeState.likedSongs.associateBy(SongItem::id)
            current(link)
                .imported.values
                .mapNotNull(liked::get)
                .distinctBy(SongItem::id)
        } else if (link.localPlaylistId.isBlank()) {
            emptyList()
        } else {
            database
                .dao()
                .playlistSongs(link.localPlaylistId)
                .first()
                .map { it.song.toSongItem() }
        }

    /** Starts mirroring [link], or syncs it again if it already exists. */
    fun sync(link: SyncLink) {
        if (!markRunning(link.key)) return
        editLinks { links -> if (links.any { it.key == link.key }) links else links + link }
        scope.launch { run(link) }
    }

    /**
     * Copies the playlist that [text] links to into the library. Returns its provider, or null if [text] is not a
     * playlist link. SoundCloud short links are expanded first and also return null.
     */
    fun importLink(text: String): SyncProvider? {
        val value = text.trim()
        if (isSoundCloudShortLink(value)) {
            scope.launch { SoundCloudCatalog.expandShortLink(value)?.let(::importLink) }
            return null
        }
        val link = publicPlaylistLink(value) ?: return null
        scope.launch {
            importCollection(
                SyncLink(provider = link.provider, account = PASTED_LINK_ACCOUNT, remoteId = link.remoteId, name = ""),
            )
        }
        return link.provider
    }

    /** Imports the liked songs and playlists that signed-in accounts gained since the last call. */
    fun importNewCollections() {
        scope.launch { importMutex.withLock { SyncProvider.entries.forEach { importAccount(it, includeRemoved = false) } } }
    }

    /** Imports every playlist of the signed-in account, including ones that were removed from syncing. */
    fun importAll(provider: SyncProvider) {
        scope.launch { importMutex.withLock { importAccount(provider, includeRemoved = true) } }
    }

    /** The signed-in YouTube Music account, null while signed out. */
    fun youtubeAccountKey(): String? =
        with(Settings.shared) { accountChannelHandle.ifBlank { accountEmail }.ifBlank { dataSyncId } }
            .takeIf { it.isNotBlank() && GlobalYouTube.innerTube.hasSapCookieAuth() }

    private suspend fun importAccount(
        provider: SyncProvider,
        includeRemoved: Boolean,
    ) {
        val prefix = "${provider.name}|"
        val seen =
            Settings.shared.providerSeenCollections
                .lines()
                .filter(String::isNotBlank)
                .toSet()
        if (!isSignedIn(provider)) {
            // Forget the account, so signing in again imports it again.
            Settings.shared.providerSeenCollections = seen.filterNot { it.startsWith(prefix) }.joinToString("\n")
            return
        }
        try {
            val account = accountOf(provider) ?: return
            val collections = collectionsOf(provider, account)
            collections.filter { includeRemoved || it.key !in seen }.forEach { importCollection(it) }
            Settings.shared.providerSeenCollections = (seen + collections.map { it.key }).joinToString("\n")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Nothing is recorded, so the next start tries again.
        }
    }

    private suspend fun accountOf(provider: SyncProvider): String? =
        when (provider) {
            SyncProvider.SPOTIFY -> spotifyAccount.profile().let { it.uri ?: it.username }
            SyncProvider.SOUNDCLOUD -> SoundCloudAccount.profile(Settings.shared.soundCloudSession)?.id
            SyncProvider.YOUTUBE_MUSIC -> youtubeAccountKey()
        }

    private suspend fun collectionsOf(
        provider: SyncProvider,
        account: String,
    ): List<SyncLink> {
        val likedName = getString(Res.string.liked_songs)

        fun liked(
            remoteId: String,
            providerName: String,
        ) = SyncLink(provider, account, remoteId, "$likedName · $providerName", liked = true)

        return when (provider) {
            SyncProvider.SPOTIFY -> {
                val providerName = getString(Res.string.import_provider_spotify)
                SpotifyImportManager.accountPlaylists(spotifyAccount.loadPlaylists(), likedName).map {
                    if (it.source == PlaylistSource.LIKED_SONGS) {
                        liked(it.uri, providerName)
                    } else {
                        SyncLink(provider, account, it.uri, it.name, artwork = it.image)
                    }
                }
            }

            SyncProvider.SOUNDCLOUD -> {
                val playlists = SoundCloudAccount.playlists(Settings.shared.soundCloudSession)
                listOf(liked(SOUNDCLOUD_LIKES_ID, getString(Res.string.music_search_source_soundcloud))) +
                    playlists.map { SyncLink(provider, account, it.id, it.title, artwork = it.artwork) }
            }

            SyncProvider.YOUTUBE_MUSIC -> {
                val playlists = GlobalYouTubeRepository.instance.youtubeAccountPlaylists()
                listOf(liked(YOUTUBE_LIKES_ID, getString(Res.string.import_source_youtube_music))) +
                    playlists
                        .filterNot { it.id == YOUTUBE_LIKES_ID }
                        .map { SyncLink(provider, account, it.id, it.title, artwork = it.thumbnail) }
            }
        }
    }

    /** Syncs [link], starting a new copy if the old one was deleted. */
    private suspend fun importCollection(link: SyncLink) {
        val stored = links.firstOrNull { it.key == link.key }
        if (stored != null && stored.localPlaylistId.isNotBlank() && database.dao().findPlaylistEntity(stored.localPlaylistId) == null) {
            unlink(link.key)
        }
        sync(link)
    }

    fun unlink(key: String) {
        editLinks { links -> links.filterNot { it.key == key } }
        statusState.update { it - key }
    }

    /** Syncs every link. Links of signed-out or other accounts fail without touching their playlists. */
    fun syncAll() {
        links
            .filter { it.account == PASTED_LINK_ACCOUNT || isSignedIn(it.provider) }
            .forEach(::sync)
    }

    private fun isSignedIn(provider: SyncProvider): Boolean =
        when (provider) {
            SyncProvider.SPOTIFY -> Settings.shared.spotifySession.isNotBlank()
            SyncProvider.SOUNDCLOUD -> Settings.shared.soundCloudSession.isNotBlank()
            SyncProvider.YOUTUBE_MUSIC -> Settings.shared.innerTubeCookie.isNotBlank()
        }

    private fun markRunning(key: String): Boolean {
        while (true) {
            val current = statusState.value
            if (current[key] == SyncStatus.Running) return false
            if (statusState.compareAndSet(current, current + (key to SyncStatus.Running))) return true
        }
    }

    private fun editLinks(change: (List<SyncLink>) -> List<SyncLink>) {
        synchronized(linksLock) {
            Settings.shared.providerSyncLinks = SyncLinkCodec.encode(change(links))
        }
    }

    private suspend fun run(link: SyncLink) {
        val status =
            try {
                syncMutex.withLock {
                    if (link.account == PASTED_LINK_ACCOUNT) {
                        syncPastedLink(link)
                    } else {
                        when (link.provider) {
                            SyncProvider.SPOTIFY -> syncSpotify(link)
                            SyncProvider.SOUNDCLOUD -> syncSoundCloud(link)
                            SyncProvider.YOUTUBE_MUSIC -> syncYouTube(link)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                statusState.update { it - link.key }
                throw cancelled
            } catch (error: SyncException) {
                SyncStatus.Failed(error.reason)
            } catch (_: Exception) {
                SyncStatus.Failed(SyncFailure.OTHER)
            }
        statusState.update { if (status == null) it - link.key else it + (link.key to status) }
    }

    private val database: MusicDatabase get() = KoinPlatform.getKoin().get()

    /** The stored link, which may be newer than the one the caller holds. */
    private fun current(link: SyncLink): SyncLink = links.firstOrNull { it.key == link.key } ?: link

    private suspend fun syncSpotify(requested: SyncLink): SyncStatus? {
        val link = current(requested)
        val generation = spotifyAccount.generation
        val profile = spotifyAccount.profile()
        if ((profile.uri ?: profile.username) != link.account) throw SyncException(SyncFailure.ACCOUNT_CHANGED)
        val tracks =
            spotifyAccount
                .importablePlaylistTracks(
                    PlaylistMeta(
                        uri = link.remoteId,
                        name = link.name,
                        source = if (link.liked) PlaylistSource.LIKED_SONGS else PlaylistSource.PLAYLIST,
                    ),
                ).filter { it.type.equals("Track", ignoreCase = true) && !it.isLocal && it.name.isNotBlank() }
        requireNotEmptied(link, tracks.size)

        if (link.liked) {
            val unknown = tracks.filter { it.uri !in link.imported }.distinctBy { it.uri }
            val matched = GlobalYouTubeRepository.instance.matchSpotifyTracks(unknown)
            if (link.imported.isEmpty() && unknown.isNotEmpty() && matched.isEmpty()) throw SyncException(SyncFailure.NO_MATCHES)
            return writeLikes(link, tracks.map { it.uri }, matched, tracks.size) {
                generation == spotifyAccount.generation && Settings.shared.spotifySession.isNotBlank()
            }
        }

        // Reuse earlier matches: matching is slow, and a failed lookup must not drop a song that was already there.
        val dao = database.dao()
        val known = mutableMapOf<String, SongItem>()
        if (link.localPlaylistId.isNotBlank()) {
            for (match in database.importTrackMatchDao().importTrackMatches(link.localPlaylistId, SPOTIFY_MATCH_PROVIDER)) {
                dao.getSongById(match.songId)?.let { known[match.trackKey] = it.toSongItem() }
            }
        }
        val unknown = tracks.filter { it.uri !in known }.distinctBy { it.uri }
        known.putAll(GlobalYouTubeRepository.instance.matchSpotifyTracks(unknown))
        val matched = tracks.mapNotNull { track -> known[track.uri]?.let { track.uri to it } }
        val songs = BlockedContent.filterSongs(matched.map { it.second })
        val songIds = songs.mapTo(mutableSetOf(), SongItem::id)

        return write(
            link = link,
            songs = songs,
            remoteCount = tracks.size,
            matches = matched.filter { it.second.id in songIds }.associate { it.first to it.second.id },
        ) { generation == spotifyAccount.generation && Settings.shared.spotifySession.isNotBlank() }
    }

    private suspend fun syncSoundCloud(requested: SyncLink): SyncStatus? {
        val link = current(requested)
        val token = Settings.shared.soundCloudSession
        if (token.isBlank() || SoundCloudAccount.profile(token)?.id != link.account) {
            throw SyncException(SyncFailure.ACCOUNT_CHANGED)
        }
        val result =
            if (link.liked) {
                SoundCloudAccount.accountLikes(token)
            } else {
                SoundCloudAccount.playlistTracks(
                    token,
                    SoundCloudAccount.AccountPlaylist(link.remoteId, link.name, link.artwork, null, null),
                )
            }
        val remoteCount = result.songs.size + result.unavailable
        requireNotEmptied(link, remoteCount)
        val songs = BlockedContent.filterSongs(result.songs)
        if (link.liked) {
            return writeLikes(link, songs.map(SongItem::id), songs.associateBy(SongItem::id), remoteCount) {
                token == Settings.shared.soundCloudSession
            }
        }
        return write(link, songs, remoteCount) { token == Settings.shared.soundCloudSession }
    }

    private suspend fun syncYouTube(requested: SyncLink): SyncStatus? {
        val link = current(requested)
        if (youtubeAccountKey() != link.account) throw SyncException(SyncFailure.ACCOUNT_CHANGED)
        val (_, songs, artwork) = youtubePlaylist(link.remoteId)
        if (link.liked) {
            val visible = BlockedContent.filterSongs(songs)
            return writeLikes(link, visible.map(SongItem::id), visible.associateBy(SongItem::id), songs.size) {
                youtubeAccountKey() == link.account
            }
        }
        return write(link.copy(artwork = link.artwork ?: artwork), BlockedContent.filterSongs(songs), songs.size) {
            youtubeAccountKey() == link.account
        }
    }

    private suspend fun youtubePlaylist(id: String) =
        PlaylistImportManager(database, GlobalYouTubeRepository.instance)
            .loadYouTubePlaylist("https://music.youtube.com/playlist?list=$id")
            .getOrThrow()

    /** Pasted links show their progress in the import card, because no provider page is open. */
    private suspend fun syncPastedLink(requested: SyncLink): SyncStatus? {
        val link = current(requested)
        val providerName =
            getString(
                when (link.provider) {
                    SyncProvider.SPOTIFY -> Res.string.import_provider_spotify
                    SyncProvider.SOUNDCLOUD -> Res.string.music_search_source_soundcloud
                    SyncProvider.YOUTUBE_MUSIC -> Res.string.import_source_youtube_music
                },
            )
        // Never take the card from an import that is still running.
        val card =
            if (PlaylistImportStatusManager.activeImport.value?.isRunning == true) {
                null
            } else {
                PlaylistImportStatusManager.startImport(link.name.ifBlank { providerName }, providerName)
            }
        try {
            var remoteCount = 0
            val (title, songs, artwork) =
                when (link.provider) {
                    SyncProvider.SPOTIFY -> {
                        val data = SpotifyUrlPlaylistImporter.loadPlaylist(link.remoteId).getOrThrow()
                        remoteCount = data.tracks.size
                        val matched =
                            PlaylistImportManager(database, GlobalYouTubeRepository.instance)
                                .resolveImportTracks(data.tracks, null, data.provider)
                                .map { it.second }
                        Triple(data.title, matched, data.coverUrl)
                    }

                    SyncProvider.SOUNDCLOUD -> {
                        val sections =
                            GlobalYouTubeRepository.instance
                                .getPlaylistResult(link.remoteId, applyContentFilters = false, allowOfflineFallback = false)
                                .getOrThrow()
                        val details =
                            sections.values
                                .flatten()
                                .filterIsInstance<PlaylistItem>()
                                .first()
                        Triple(details.title, sections.playlistSongOccurrences(), details.thumbnail)
                    }

                    SyncProvider.YOUTUBE_MUSIC -> {
                        youtubePlaylist(link.remoteId)
                    }
                }
            if (remoteCount == 0) remoteCount = songs.size
            requireNotEmptied(link, remoteCount)
            val named = link.copy(name = link.name.ifBlank { title }, artwork = link.artwork ?: artwork)
            val visible = BlockedContent.filterSongs(songs)
            val status = write(named, visible, remoteCount) { true }
            card?.let {
                PlaylistImportStatusManager.complete(
                    it,
                    ImportProgressState.Completed(named.name, remoteCount, visible.size, visible.size, named.name),
                )
            }
            return status
        } catch (cancelled: CancellationException) {
            card?.let(PlaylistImportStatusManager::clear)
            throw cancelled
        } catch (error: Exception) {
            card?.let {
                PlaylistImportStatusManager.fail(it, ImportProgressState.Failed(getString(Res.string.provider_import_failed), error))
            }
            // A link that never produced a copy is dropped, so pasting it again starts over.
            if (link.localPlaylistId.isBlank()) editLinks { links -> links.filterNot { it.key == link.key } }
            throw error
        }
    }

    /** An empty answer for a collection that had tracks is more likely a provider fault than a real clear-out. */
    private fun requireNotEmptied(
        link: SyncLink,
        remoteCount: Int,
    ) {
        if (remoteCount == 0 && link.trackCount > 0) throw SyncException(SyncFailure.REMOTE_EMPTY)
    }

    /**
     * Adds the provider's liked songs to MetroWave's own liked songs. [keys] are all provider tracks, newest first,
     * and [found] holds the songs of those that can be played. Nothing is ever removed from the liked songs.
     */
    private suspend fun writeLikes(
        link: SyncLink,
        keys: List<String>,
        found: Map<String, SongItem>,
        remoteCount: Int,
        sameAccount: () -> Boolean,
    ): SyncStatus? {
        if (remoteCount > 0 && found.isEmpty() && link.imported.isEmpty()) throw SyncException(SyncFailure.NO_MATCHES)
        if (!sameAccount()) throw SyncException(SyncFailure.ACCOUNT_CHANGED)
        if (links.none { it.key == link.key }) return null

        val fresh =
            keys
                .distinct()
                .filter { it !in link.imported }
                .mapNotNull { key -> found[key]?.let { key to it } }
                .toMap()
        val songs = BlockedContent.filterSongs(fresh.values.toList())
        val before = SongLikeState.likedSongs.size
        // The first import keeps the user's own likes on top. Later ones are new likes, so they go first.
        if (link.imported.isEmpty()) SongLikeState.appendLikes(songs) else SongLikeState.addLikes(songs.asReversed())
        val added = SongLikeState.likedSongs.size - before
        val songIds = songs.mapTo(hashSetOf(), SongItem::id)
        val imported = importedLikes(link.imported, keys, fresh.filterValues { it.id in songIds }.mapValues { it.value.id })
        // Older versions mirrored liked songs into their own playlist. Its songs are in the liked songs now.
        if (link.localPlaylistId.isNotBlank()) database.dao().deletePlaylistById(link.localPlaylistId)
        editLinks {
            it.updated(
                link.copy(
                    localPlaylistId = "",
                    imported = imported,
                    lastSyncedAt = Clock.System.now().toEpochMilliseconds(),
                    trackCount = remoteCount,
                    unavailable = (remoteCount - keys.count(imported::containsKey)).coerceAtLeast(0),
                ),
            )
        }
        return SyncStatus.Done(added, 0)
    }

    private suspend fun write(
        link: SyncLink,
        songs: List<SongItem>,
        remoteCount: Int,
        matches: Map<String, String> = emptyMap(),
        sameAccount: () -> Boolean,
    ): SyncStatus? {
        if (remoteCount > 0 && songs.isEmpty()) throw SyncException(SyncFailure.NO_MATCHES)
        if (!sameAccount()) throw SyncException(SyncFailure.ACCOUNT_CHANGED)
        // Unlinked while loading.
        if (links.none { it.key == link.key }) return null

        val database = database
        val dao = database.dao()
        val existing = link.localPlaylistId.takeIf(String::isNotBlank)?.let { dao.findPlaylistEntity(it) }
        // The user deleted the copy, so stop mirroring instead of bringing it back.
        if (link.localPlaylistId.isNotBlank() && (existing == null || !existing.isLocal)) {
            unlink(link.key)
            return null
        }
        val playlist =
            existing ?: PlaylistEntity(
                name = link.name,
                isLocal = true,
                thumbnailUrl = link.artwork ?: songs.firstOrNull()?.thumbnail,
                customThumbnailUrl = link.artwork,
            )
        val previousIds =
            if (existing == null) emptyList() else dao.playlistSongMaps(playlist.id, Int.MIN_VALUE).map { it.songId }
        val nextIds = songs.map(SongItem::id)
        if (existing == null || previousIds != nextIds) {
            PlaylistImportManager(database, GlobalYouTubeRepository.instance).replaceLocalPlaylist(playlist, songs)
        }
        val synced =
            link.copy(
                localPlaylistId = playlist.id,
                lastSyncedAt = Clock.System.now().toEpochMilliseconds(),
                trackCount = remoteCount,
                unavailable = (remoteCount - songs.size).coerceAtLeast(0),
            )
        editLinks { it.updated(synced) }
        if (matches.isNotEmpty()) {
            database.useWriterConnection { connection ->
                connection.immediateTransaction {
                    database.importTrackMatchDao().upsert(
                        matches.map { (uri, songId) -> ImportTrackMatch(playlist.id, SPOTIFY_MATCH_PROVIDER, uri, songId) },
                    )
                }
            }
        }
        val (added, removed) = syncChanges(previousIds, nextIds)
        return SyncStatus.Done(added, removed)
    }
}
