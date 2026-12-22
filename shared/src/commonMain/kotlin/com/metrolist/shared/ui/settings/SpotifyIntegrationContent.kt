package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_logout
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.import_playlist
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.refresh
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.spotify_home_toggle
import com.metrolist.shared.generated.resources.spotify_import_error_sign_in_failed
import com.metrolist.shared.generated.resources.spotify_library_load_failed
import com.metrolist.shared.generated.resources.spotify_load_more_tracks
import com.metrolist.shared.generated.resources.spotify_no_recording
import com.metrolist.shared.generated.resources.spotify_play_loaded
import com.metrolist.shared.generated.resources.spotify_search_toggle
import com.metrolist.shared.generated.resources.spotify_sign_in
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.SpotifyImportManager
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import meow.nyx.spotlib.AccountProfile
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import meow.nyx.spotlib.SpotifySessionExpiredException
import meow.nyx.spotlib.TrackItem
import org.jetbrains.compose.resources.stringResource

typealias ProviderSessionLoginContent = @Composable (Boolean, String?, () -> Unit, (String) -> Unit, () -> Unit) -> Unit

typealias SpotifyLoginContent = ProviderSessionLoginContent

@Composable
fun SpotifyIntegrationContent(
    loginContent: SpotifyLoginContent,
    onPlay: (List<SongItem>) -> Unit,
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
    var searchEnabled by remember { mutableStateOf(Settings.shared.spotifySearchEnabled) }
    var homeEnabled by remember { mutableStateOf(Settings.shared.spotifyHomeEnabled) }
    val connected = Settings.shared.spotifySession.isNotBlank()
    val signInError = stringResource(Res.string.spotify_import_error_sign_in_failed)
    val libraryError = stringResource(Res.string.spotify_library_load_failed)
    val likedSongsName = stringResource(Res.string.liked_songs)
    val noRecording = stringResource(Res.string.spotify_no_recording)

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

    fun play(items: List<TrackItem>) =
        launchOperation {
            val generation = spotifyAccount.generation
            val songs = GlobalYouTubeRepository.instance.resolveSpotifyTracks(items)
            if (generation != spotifyAccount.generation || Settings.shared.spotifySession.isBlank()) return@launchOperation
            if (songs.isEmpty()) error = noRecording else onPlay(songs)
        }

    LaunchedEffect(connected) {
        if (connected) launchOperation { loadLibrary() } else clearLibrary()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        if (busy && !loginOpen) CircularProgressIndicator()
        if (!loginOpen) error?.let { Text(it) }
        saved?.let { Text(it) }
        if (!connected) {
            Button(enabled = !busy, onClick = {
                error = null
                loginOpen = true
            }) {
                Text(stringResource(Res.string.spotify_sign_in))
            }
        } else {
            account?.let { (it.name ?: it.username)?.let { name -> Text(name) } }
            OutlinedButton(enabled = !busy, onClick = {
                spotifyAccount.logout()
                account = null
                playlists = emptyList()
                selected = null
                tracks = emptyList()
                next = null
                error = null
            }) {
                Text(stringResource(Res.string.action_logout))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.spotify_home_toggle), Modifier.weight(1f))
                Switch(homeEnabled, onCheckedChange = {
                    homeEnabled = it
                    Settings.shared.spotifyHomeEnabled = it
                })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.spotify_search_toggle), Modifier.weight(1f))
                Switch(searchEnabled, onCheckedChange = {
                    searchEnabled = it
                    Settings.shared.spotifySearchEnabled = it
                })
            }

            val playlist = selected
            if (playlist == null) {
                OutlinedButton(enabled = !busy, onClick = { launchOperation { loadLibrary() } }) {
                    Text(stringResource(Res.string.refresh))
                }
                if (playlists.isEmpty() && !busy) Text(stringResource(Res.string.nothing_to_show))
                if (error != null) {
                    TextButton(enabled = !busy, onClick = { launchOperation { loadLibrary() } }) {
                        Text(stringResource(Res.string.retry))
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(playlists, key = { it.uri }) { entry ->
                        TextButton(enabled = !busy, onClick = {
                            selected = entry
                            loadTracks(entry, 0)
                        }) {
                            Text(if (entry.source == PlaylistSource.LIKED_SONGS) likedSongsName else entry.name)
                        }
                    }
                }
            } else {
                Text(
                    if (playlist.source == PlaylistSource.LIKED_SONGS) likedSongsName else playlist.name,
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(enabled = !busy, onClick = {
                    selected = null
                    tracks = emptyList()
                    next = null
                    error = null
                    saved = null
                }) { Text(stringResource(Res.string.back)) }
                Button(enabled = !busy && tracks.isNotEmpty(), onClick = { play(tracks) }) {
                    Text(stringResource(Res.string.spotify_play_loaded))
                }
                OutlinedButton(enabled = !busy, onClick = {
                    launchOperation {
                        val generation = spotifyAccount.generation
                        val allTracks = spotifyAccount.importablePlaylistTracks(playlist)
                        val songs = GlobalYouTubeRepository.instance.resolveSpotifyTracks(allTracks)
                        if (generation != spotifyAccount.generation || Settings.shared.spotifySession.isBlank()) return@launchOperation
                        if (songs.isEmpty()) {
                            error = noRecording
                        } else {
                            val name = if (playlist.source == PlaylistSource.LIKED_SONGS) likedSongsName else playlist.name
                            saved = saveProviderPlaylist(name, songs, playlist.image, allTracks.size - songs.size)
                        }
                    }
                }) { Text(stringResource(Res.string.import_playlist)) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(tracks) { track ->
                        TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { play(listOf(track)) }) {
                            Text((listOf(track.name) + track.artists).joinToString(" · "))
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
}
