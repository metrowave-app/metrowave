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
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_logout
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.spotify_home_toggle
import com.metrolist.shared.generated.resources.spotify_library_load_failed
import com.metrolist.shared.generated.resources.spotify_load_more_tracks
import com.metrolist.shared.generated.resources.spotify_no_recording
import com.metrolist.shared.generated.resources.spotify_play_loaded
import com.metrolist.shared.generated.resources.spotify_save_loaded
import com.metrolist.shared.generated.resources.spotify_saved_tracks
import com.metrolist.shared.generated.resources.spotify_search_toggle
import com.metrolist.shared.generated.resources.spotify_sign_in
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import meow.nyx.spotlib.AccountProfile
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import meow.nyx.spotlib.TrackItem
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

typealias SpotifyLoginContent = @Composable (Boolean, String?, () -> Unit, (String) -> Unit, () -> Unit) -> Unit

@Composable
internal fun SpotifyIntegrationContent(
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
    var saved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var searchEnabled by remember { mutableStateOf(Settings.shared.spotifySearchEnabled) }
    var homeEnabled by remember { mutableStateOf(Settings.shared.spotifyHomeEnabled) }
    val libraryError = stringResource(Res.string.spotify_library_load_failed)
    val likedSongsName = stringResource(Res.string.liked_songs)
    val noRecording = stringResource(Res.string.spotify_no_recording)

    suspend fun loadLibrary() {
        account = spotifyAccount.profile()
        playlists = spotifyAccount.loadPlaylists()
    }

    fun launchOperation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        saved = false
        job =
            scope.launch {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = libraryError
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
            val songs = GlobalYouTubeRepository.instance.resolveSpotifyTracks(items)
            if (songs.isEmpty()) error = noRecording else onPlay(songs)
        }

    LaunchedEffect(Unit) {
        if (Settings.shared.spotifySession.isNotBlank()) launchOperation { loadLibrary() }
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
        if (busy) CircularProgressIndicator()
        error?.let { Text(it) }
        if (saved) Text(stringResource(Res.string.spotify_saved_tracks))
        if (account == null) {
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
                TextButton(enabled = !busy, onClick = {
                    selected = null
                    tracks = emptyList()
                    next = null
                    error = null
                }) { Text(stringResource(Res.string.back)) }
                Button(enabled = !busy && tracks.isNotEmpty(), onClick = { play(tracks) }) {
                    Text(stringResource(Res.string.spotify_play_loaded))
                }
                OutlinedButton(enabled = !busy && tracks.isNotEmpty(), onClick = {
                    launchOperation {
                        val repository = GlobalYouTubeRepository.instance
                        val songs = repository.resolveSpotifyTracks(tracks)
                        if (songs.isEmpty()) {
                            error = noRecording
                        } else {
                            val database = KoinPlatform.getKoin().get<MusicDatabase>()
                            val name = if (playlist.source == PlaylistSource.LIKED_SONGS) likedSongsName else playlist.name
                            PlaylistImportManager(
                                database,
                                repository,
                            ).import(name, songs, PlaylistImportManager.Destination.NewLocal).getOrThrow()
                            saved = true
                        }
                    }
                }) { Text(stringResource(Res.string.spotify_save_loaded)) }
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
