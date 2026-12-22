package com.metrolist.shared.providersync

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.ImportTrackMatch
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.state.GlobalYouTubeRepository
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

/** Mirrors provider playlists into local playlists. It only reads from the provider. */
object ProviderSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val linksLock = SynchronizedObject()
    private val statusState = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, SyncStatus>> = statusState.asStateFlow()

    /** Snapshot state read, so composables recompose when links change. */
    val links: List<SyncLink> get() = SyncLinkCodec.decode(Settings.shared.providerSyncLinks)

    /** The songs of the local copy of [link], empty if it has not been created or was deleted. */
    suspend fun localSongs(link: SyncLink): List<SongItem> =
        if (link.localPlaylistId.isBlank()) {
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

    fun unlink(key: String) {
        editLinks { links -> links.filterNot { it.key == key } }
        statusState.update { it - key }
    }

    /** Syncs links that are due. Links of signed-out or other accounts fail without touching their playlists. */
    fun autoSync() {
        if (!Settings.shared.providerAutoSync) return
        val now = Clock.System.now().toEpochMilliseconds()
        links
            .filter { it.isDue(now) && it.isSignedIn() }
            .forEach(::sync)
    }

    private fun SyncLink.isSignedIn(): Boolean =
        when (provider) {
            SyncProvider.SPOTIFY -> Settings.shared.spotifySession.isNotBlank()
            SyncProvider.SOUNDCLOUD -> Settings.shared.soundCloudSession.isNotBlank()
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
                    when (link.provider) {
                        SyncProvider.SPOTIFY -> syncSpotify(link)
                        SyncProvider.SOUNDCLOUD -> syncSoundCloud(link)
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
        return write(link, songs, remoteCount) { token == Settings.shared.soundCloudSession }
    }

    /** An empty answer for a collection that had tracks is more likely a provider fault than a real clear-out. */
    private fun requireNotEmptied(
        link: SyncLink,
        remoteCount: Int,
    ) {
        if (remoteCount == 0 && link.trackCount > 0) throw SyncException(SyncFailure.REMOTE_EMPTY)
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
