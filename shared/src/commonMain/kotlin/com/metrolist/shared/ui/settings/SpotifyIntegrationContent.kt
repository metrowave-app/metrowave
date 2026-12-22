@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_logout
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.import_provider_spotify
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.n_track
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.provider_connected
import com.metrolist.shared.generated.resources.provider_open
import com.metrolist.shared.generated.resources.provider_playlist_count
import com.metrolist.shared.generated.resources.provider_save_copy
import com.metrolist.shared.generated.resources.provider_search_playlists
import com.metrolist.shared.generated.resources.provider_search_tracks
import com.metrolist.shared.generated.resources.provider_show_more
import com.metrolist.shared.generated.resources.provider_synced_count
import com.metrolist.shared.generated.resources.refresh
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.spotify_home_toggle
import com.metrolist.shared.generated.resources.spotify_import_error_sign_in_failed
import com.metrolist.shared.generated.resources.spotify_integration_description
import com.metrolist.shared.generated.resources.spotify_library_load_failed
import com.metrolist.shared.generated.resources.spotify_load_more_tracks
import com.metrolist.shared.generated.resources.spotify_no_recording
import com.metrolist.shared.generated.resources.spotify_search_toggle
import com.metrolist.shared.generated.resources.spotify_sign_in
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.shuffledSongs
import com.metrolist.shared.providersync.ProviderSync
import com.metrolist.shared.providersync.SyncLink
import com.metrolist.shared.providersync.SyncProvider
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.SpotifyImportManager
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.icons.MetrolistIconsBrand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import meow.nyx.spotlib.AccountProfile
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import meow.nyx.spotlib.SpotifySessionExpiredException
import meow.nyx.spotlib.TrackItem
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

typealias ProviderSessionLoginContent = @Composable (Boolean, String?, () -> Unit, (String) -> Unit, () -> Unit) -> Unit

typealias SpotifyLoginContent = ProviderSessionLoginContent

@Composable
fun SpotifyIntegrationContent(
    loginContent: SpotifyLoginContent,
    onPlay: (List<SongItem>) -> Unit,
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var loginOpen by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf<AccountProfile?>(null) }
    var playlists by remember { mutableStateOf(emptyList<PlaylistMeta>()) }
    var selected by remember { mutableStateOf<PlaylistMeta?>(null) }
    var tracks by remember { mutableStateOf(emptyList<TrackItem>()) }
    var next by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var playlistQuery by remember { mutableStateOf("") }
    var trackQuery by remember { mutableStateOf("") }
    var shown by remember { mutableIntStateOf(PROVIDER_PAGE_SIZE) }
    val connected = Settings.shared.spotifySession.isNotBlank()
    val signInError = stringResource(Res.string.spotify_import_error_sign_in_failed)
    val libraryError = stringResource(Res.string.spotify_library_load_failed)
    val likedSongsName = stringResource(Res.string.liked_songs)
    val noRecording = stringResource(Res.string.spotify_no_recording)
    val providerName = stringResource(Res.string.import_provider_spotify)
    val accountKey = account?.let { it.uri ?: it.username }
    val links = ProviderSync.links.filter { it.provider == SyncProvider.SPOTIFY && it.account == accountKey }

    fun nameOf(playlist: PlaylistMeta) = if (playlist.source == PlaylistSource.LIKED_SONGS) likedSongsName else playlist.name

    fun linkOf(playlist: PlaylistMeta): SyncLink? = links.firstOrNull { it.remoteId == playlist.uri }

    fun toggleSync(playlist: PlaylistMeta) {
        val link = linkOf(playlist)
        if (link != null) {
            ProviderSync.unlink(link.key)
            return
        }
        val owner = accountKey ?: return
        val liked = playlist.source == PlaylistSource.LIKED_SONGS
        ProviderSync.sync(
            SyncLink(
                provider = SyncProvider.SPOTIFY,
                account = owner,
                remoteId = playlist.uri,
                name = if (liked) "$likedSongsName · $providerName" else playlist.name,
                liked = liked,
                artwork = playlist.image,
            ),
        )
    }

    fun clearLibrary() {
        account = null
        playlists = emptyList()
        selected = null
        tracks = emptyList()
        next = null
    }

    suspend fun loadLibrary() {
        playlists = SpotifyImportManager.accountPlaylists(spotifyAccount.loadPlaylists(), likedSongsName)
        account =
            try {
                spotifyAccount.profile()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: SpotifySessionExpiredException) {
                throw expired
            } catch (_: Exception) {
                null
            }
    }

    fun launchOperation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        saved = null
        job =
            scope.launch {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (Settings.shared.spotifySession.isBlank()) clearLibrary()
                    error = if (loginOpen) signInError else libraryError
                } finally {
                    busy = false
                }
            }
    }

    fun loadTracks(
        playlist: PlaylistMeta,
        offset: Int,
    ) = launchOperation {
        val (items, continuation) = spotifyAccount.libraryPage(playlist, offset)
        tracks = if (offset == 0) items else tracks + items
        next = continuation
    }

    suspend fun playTracks(
        items: List<TrackItem>,
        shuffle: Boolean,
    ) {
        val generation = spotifyAccount.generation
        val songs = GlobalYouTubeRepository.instance.resolveSpotifyTracks(items)
        if (generation != spotifyAccount.generation || Settings.shared.spotifySession.isBlank()) return
        if (songs.isEmpty()) error = noRecording else onPlay(if (shuffle) songs.shuffledSongs() else songs)
    }

    // A synced copy is already matched, so it starts at once and plays the whole collection.
    fun playCollection(
        playlist: PlaylistMeta,
        shuffle: Boolean,
    ) = launchOperation {
        val local = linkOf(playlist)?.let { ProviderSync.localSongs(it) }.orEmpty()
        if (local.isNotEmpty()) {
            onPlay(if (shuffle) local.shuffledSongs() else local)
        } else {
            playTracks(spotifyAccount.libraryPage(playlist, 0).first, shuffle)
        }
    }

    fun open(playlist: PlaylistMeta) {
        selected = playlist
        tracks = emptyList()
        trackQuery = ""
        loadTracks(playlist, 0)
    }

    LaunchedEffect(connected) {
        if (connected) {
            launchOperation {
                loadLibrary()
                ProviderSync.autoSync()
            }
        } else {
            clearLibrary()
        }
    }

    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (loginOpen) {
            loginContent(
                busy,
                error,
                { error = null },
                { cookie ->
                    launchOperation {
                        spotifyAccount.authenticate(cookie)
                        clearLibrary()
                        loginOpen = false
                        loadLibrary()
                    }
                },
                {
                    job?.cancel()
                    loginOpen = false
                    error = null
                },
            )
        }

        if (!connected) {
            ProviderHero(
                accent = SpotifyAccent,
                icon = MetrolistIconsBrand.Spotify,
                title = providerName,
                subtitle = stringResource(Res.string.spotify_integration_description),
            ) {
                ProviderPrimaryAction(
                    stringResource(Res.string.spotify_sign_in),
                    MetrolistIcons.AutoMirrored.Filled.Login,
                    enabled = !busy,
                ) {
                    error = null
                    loginOpen = true
                }
            }
            if (!loginOpen) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            return@Column
        }

        val liked = playlists.firstOrNull { it.source == PlaylistSource.LIKED_SONGS }
        ProviderHero(
            accent = SpotifyAccent,
            icon = MetrolistIconsBrand.Spotify,
            title = account?.let { it.name ?: it.username } ?: providerName,
            subtitle = stringResource(Res.string.provider_connected),
            avatar = account?.avatar,
            stats =
                listOf(
                    stringResource(Res.string.provider_playlist_count, playlists.count { it.source == PlaylistSource.PLAYLIST }),
                    stringResource(Res.string.provider_synced_count, links.size),
                ),
        ) {
            if (liked != null) {
                ProviderPrimaryAction(likedSongsName, MetrolistIcons.Filled.PlayArrow, enabled = !busy) {
                    playCollection(liked, shuffle = false)
                }
                ProviderAction(stringResource(Res.string.shuffle), MetrolistIcons.Filled.Shuffle, !busy) {
                    playCollection(liked, shuffle = true)
                }
            }
            ProviderAction(stringResource(Res.string.refresh), MetrolistIcons.Outlined.Refresh, !busy) {
                launchOperation { loadLibrary() }
            }
            ProviderAction(stringResource(Res.string.action_logout), MetrolistIcons.AutoMirrored.Filled.Logout, !busy) {
                spotifyAccount.logout()
                clearLibrary()
                error = null
            }
        }

        if (busy && !loginOpen) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        if (!loginOpen) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        saved?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

        val playlist = selected
        if (playlist == null) {
            ProviderSyncPanel(SyncProvider.SPOTIFY, providerName, accountKey)
            ProviderPanel {
                ProviderToggleRow(stringResource(Res.string.spotify_home_toggle), Settings.shared.spotifyHomeEnabled, {
                    Settings.shared.spotifyHomeEnabled = it
                })
                ProviderToggleRow(stringResource(Res.string.spotify_search_toggle), Settings.shared.spotifySearchEnabled, {
                    Settings.shared.spotifySearchEnabled = it
                })
            }
            if (playlists.size > PROVIDER_PAGE_SIZE) {
                ProviderSearchField(playlistQuery, stringResource(Res.string.provider_search_playlists)) {
                    playlistQuery = it
                    shown = PROVIDER_PAGE_SIZE
                }
            }
            val matching = playlists.filter { nameOf(it).contains(playlistQuery.trim(), ignoreCase = true) }
            matching.take(shown).forEach { entry ->
                val count = entry.trackCount.takeIf { it > 0 }
                ProviderCollectionCard(
                    title = nameOf(entry),
                    subtitle =
                        listOfNotNull(
                            entry.owner,
                            count?.let {
                                pluralStringResource(Res.plurals.n_track, it, it)
                            },
                        ).joinToString(" · ").ifBlank { null },
                    artwork = entry.image,
                    fallback =
                        if (entry.source == PlaylistSource.LIKED_SONGS) {
                            MetrolistIcons.Filled.Favorite
                        } else {
                            MetrolistIcons.AutoMirrored.Filled.QueueMusic
                        },
                    accent = SpotifyAccent,
                    enabled = !busy,
                    link = linkOf(entry),
                    canSync = accountKey != null,
                    onOpen = { open(entry) },
                    onPlay = { playCollection(entry, shuffle = false) },
                    onShuffle = { playCollection(entry, shuffle = true) },
                    onToggleSync = { toggleSync(entry) },
                )
            }
            if (matching.size > shown) {
                OutlinedButton(onClick = { shown += PROVIDER_PAGE_SIZE }) { Text(stringResource(Res.string.provider_show_more)) }
            }
            if (matching.isEmpty() && !busy) {
                Text(stringResource(Res.string.nothing_to_show))
                if (error != null) {
                    TextButton(onClick = { launchOperation { loadLibrary() } }) { Text(stringResource(Res.string.retry)) }
                }
            }
        } else {
            val link = linkOf(playlist)
            ProviderAction(stringResource(Res.string.back), MetrolistIcons.AutoMirrored.Filled.ArrowBack, !busy) {
                selected = null
                tracks = emptyList()
                next = null
                error = null
                saved = null
            }
            ProviderPanel {
                ProviderArtwork(playlist.image, MetrolistIconsBrand.Spotify, SpotifyAccent, 120.dp)
                Text(nameOf(playlist), style = MaterialTheme.typography.headlineSmall)
                if (link != null) ProviderSyncStatus(link)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProviderPrimaryAction(
                        stringResource(Res.string.play),
                        MetrolistIcons.Filled.PlayArrow,
                        enabled = !busy && tracks.isNotEmpty(),
                    ) {
                        if (link != null) playCollection(playlist, shuffle = false) else launchOperation { playTracks(tracks, false) }
                    }
                    ProviderAction(stringResource(Res.string.shuffle), MetrolistIcons.Filled.Shuffle, !busy && tracks.isNotEmpty()) {
                        if (link != null) playCollection(playlist, shuffle = true) else launchOperation { playTracks(tracks, true) }
                    }
                    ProviderSyncButton(link, accountKey != null) { toggleSync(playlist) }
                    ProviderAction(stringResource(Res.string.provider_save_copy), MetrolistIcons.AutoMirrored.Filled.PlaylistAdd, !busy) {
                        launchOperation {
                            val generation = spotifyAccount.generation
                            val allTracks = spotifyAccount.importablePlaylistTracks(playlist)
                            val songs = GlobalYouTubeRepository.instance.resolveSpotifyTracks(allTracks)
                            if (generation != spotifyAccount.generation || Settings.shared.spotifySession.isBlank()) return@launchOperation
                            if (songs.isEmpty()) {
                                error = noRecording
                            } else {
                                saved = saveProviderPlaylist(nameOf(playlist), songs, playlist.image, allTracks.size - songs.size)
                            }
                        }
                    }
                    if (onOpenUrl != null) {
                        ProviderAction(
                            stringResource(Res.string.provider_open, providerName),
                            MetrolistIcons.AutoMirrored.Filled.OpenInNew,
                        ) {
                            onOpenUrl(spotifyWebUrl(playlist))
                        }
                    }
                }
            }
            ProviderSearchField(trackQuery, stringResource(Res.string.provider_search_tracks)) { trackQuery = it }
            val matching =
                tracks.filter { track ->
                    (listOf(track.name) + track.artists).any { it.contains(trackQuery.trim(), ignoreCase = true) }
                }
            matching.forEach { track ->
                TextButton(
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { launchOperation { playTracks(listOf(track), false) } },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            track.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            track.artists.joinToString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            next?.let { offset ->
                OutlinedButton(enabled = !busy, onClick = { loadTracks(playlist, offset) }) {
                    Text(stringResource(Res.string.spotify_load_more_tracks))
                }
            }
            if (!busy && tracks.isEmpty()) {
                if (error == null) {
                    Text(stringResource(Res.string.nothing_to_show))
                } else {
                    TextButton(onClick = { loadTracks(playlist, 0) }) { Text(stringResource(Res.string.retry)) }
                }
            }
        }
    }
}

private fun spotifyWebUrl(playlist: PlaylistMeta): String =
    if (playlist.source == PlaylistSource.LIKED_SONGS) {
        "https://open.spotify.com/collection/tracks"
    } else {
        "https://open.spotify.com/playlist/" + playlist.uri.substringAfterLast(':')
    }
