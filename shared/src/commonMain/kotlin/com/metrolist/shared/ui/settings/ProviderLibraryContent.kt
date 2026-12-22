package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.api.parseSoundCloudLink
import com.metrolist.shared.api.playlistSongOccurrences
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_logout
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.import_playlist
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.provider_import_failed
import com.metrolist.shared.generated.resources.provider_import_finished
import com.metrolist.shared.generated.resources.provider_import_partial
import com.metrolist.shared.generated.resources.provider_library_failed
import com.metrolist.shared.generated.resources.provider_library_next
import com.metrolist.shared.generated.resources.provider_playlist_link
import com.metrolist.shared.generated.resources.refresh
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.soundcloud_like
import com.metrolist.shared.generated.resources.soundcloud_like_failed
import com.metrolist.shared.generated.resources.soundcloud_login_failed
import com.metrolist.shared.generated.resources.soundcloud_login_note
import com.metrolist.shared.generated.resources.soundcloud_sign_in
import com.metrolist.shared.generated.resources.unlike
import com.metrolist.shared.generated.resources.youtube_music_sign_in
import com.metrolist.shared.model.MusicSearchSource
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayName
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

@Composable
fun SoundCloudIntegrationContent(
    loginContent: ProviderSessionLoginContent?,
    onDirectLoginFinished: (() -> Unit)? = null,
    onPlay: ((List<SongItem>) -> Unit)? = null,
    replaceSession: Boolean = false,
) {
    val token = Settings.shared.soundCloudSession
    val directLogin = onDirectLoginFinished != null
    var directLoginFinished by remember { mutableStateOf(false) }
    fun finishDirectLogin() {
        if (onDirectLoginFinished != null && !directLoginFinished) {
            directLoginFinished = true
            onDirectLoginFinished()
        }
    }

    val alreadyConnectedAtEntry = remember(directLogin) { directLogin && !replaceSession && token.isNotBlank() }
    if (alreadyConnectedAtEntry) {
        LaunchedEffect(Unit) { finishDirectLogin() }
        return
    }

    val scope = rememberCoroutineScope()
    var loginOpen by remember(directLogin) { mutableStateOf(directLogin) }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var loginError by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var playlists by remember(token) { mutableStateOf<List<SoundCloudAccount.AccountPlaylist>?>(null) }
    var loadFailed by remember(token) { mutableStateOf(false) }

    LaunchedEffect(token, revision) {
        if (directLogin || token.isBlank()) return@LaunchedEffect
        loadFailed = false
        playlists = null
        try {
            playlists = SoundCloudAccount.playlists(token)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (loginOpen && loginContent != null) {
            loginContent(
                loginJob?.isActive == true,
                if (loginError) stringResource(Res.string.soundcloud_login_failed) else null,
                { loginError = false },
                { credential ->
                    if (loginJob?.isActive != true) {
                        loginJob =
                            scope.launch {
                                try {
                                    SoundCloudAccount.connect(credential)
                                    loginOpen = false
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    loginError = true
                                } finally {
                                    loginJob = null
                                }
                                if (!loginOpen) finishDirectLogin()
                            }
                    }
                },
                {
                    loginJob?.cancel()
                    loginOpen = false
                    loginError = false
                    finishDirectLogin()
                },
            )
        }

        if (directLogin) return@Column

        if (token.isBlank()) {
            if (loginContent != null) {
                Text(stringResource(Res.string.soundcloud_login_note))
                Button(onClick = { loginOpen = true }) { Text(stringResource(Res.string.soundcloud_sign_in)) }
            }
        } else {
            OutlinedButton(onClick = SoundCloudAccount::disconnect) { Text(stringResource(Res.string.action_logout)) }
            OutlinedButton(onClick = {
                revision++
                SoundCloudAccount.refreshLibrary()
            }) { Text(stringResource(Res.string.refresh)) }
            if (onPlay != null) {
                key(token, revision) { SoundCloudTracks(token, playlists.orEmpty(), onPlay) }
            }
            ProviderLibraryStatus(playlists, loadFailed, retry = { revision++ })
            if (onPlay == null) {
                key(token) {
                    ProviderPlaylistRows(playlists.orEmpty(), { it.title }) { playlist ->
                        val tracks = SoundCloudAccount.playlistTracks(token, playlist)
                        check(Settings.shared.soundCloudSession == token)
                        saveProviderPlaylist(playlist.title, tracks.songs, playlist.artwork, tracks.unavailable)
                    }
                }
            }
        }
        if (onPlay == null) ProviderPlaylistLinkImport(MusicSearchSource.SOUNDCLOUD)
    }
}

@Composable
private fun SoundCloudTracks(
    token: String,
    playlists: List<SoundCloudAccount.AccountPlaylist>,
    onPlay: (List<SongItem>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var likes by remember { mutableStateOf<SoundCloudAccount.PlaylistTracks?>(null) }
    var selected by remember { mutableStateOf<SoundCloudAccount.AccountPlaylist?>(null) }
    var tracks by remember(selected) { mutableStateOf<SoundCloudAccount.PlaylistTracks?>(null) }
    var failed by remember(selected) { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    var updateFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(selected, attempt) {
        failed = false
        try {
            val playlist = selected
            if (playlist == null) {
                if (likes == null) likes = SoundCloudAccount.accountLikes(token)
            } else {
                tracks = SoundCloudAccount.playlistTracks(token, playlist)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    if (selected == null) {
        Text(stringResource(Res.string.playlists), style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp)) {
            itemsIndexed(playlists, key = { _, playlist -> playlist.id }) { _, playlist ->
                TextButton(onClick = { selected = playlist }) { Text(playlist.title) }
            }
        }
    } else {
        TextButton(onClick = { selected = null }) { Text(stringResource(Res.string.back)) }
    }
    val current = if (selected == null) likes else tracks
    Text(selected?.title ?: stringResource(Res.string.liked_songs), style = MaterialTheme.typography.titleMedium)
    ProviderLibraryStatus(current?.songs, failed, retry = { attempt++ })
    if (updateFailed) Text(stringResource(Res.string.soundcloud_like_failed), color = MaterialTheme.colorScheme.error)
    val loaded = current?.songs.orEmpty()
    val likedIds = remember(likes) { likes?.songs?.mapTo(mutableSetOf(), SongItem::id) }
    if (loaded.isEmpty()) return
    Button(onClick = { onPlay(loaded) }) { Text(stringResource(Res.string.play)) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        itemsIndexed(loaded) { index, song ->
            Row {
                TextButton(modifier = Modifier.weight(1f), onClick = { onPlay(loaded.drop(index)) }) {
                    Text(song.title + " · " + song.artists.joinToString { it.displayName })
                }
                val trackId = current?.editableIds?.get(song.id)
                if (trackId != null && likedIds != null) {
                    val liked = song.id in likedIds
                    TextButton(
                        enabled = !updating,
                        onClick = {
                            updating = true
                            updateFailed = false
                            scope.launch {
                                try {
                                    SoundCloudAccount.setLiked(token, trackId, !liked)
                                    likes =
                                        likes?.let { previous ->
                                            if (liked) {
                                                previous.copy(
                                                    songs = previous.songs.filterNot { it.id == song.id },
                                                    editableIds = previous.editableIds - song.id,
                                                )
                                            } else {
                                                previous.copy(
                                                    songs = listOf(song) + previous.songs,
                                                    editableIds = previous.editableIds + (song.id to trackId),
                                                )
                                            }
                                        }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    updateFailed = true
                                } finally {
                                    updating = false
                                }
                            }
                        },
                    ) { Text(stringResource(if (liked) Res.string.unlike else Res.string.soundcloud_like)) }
                }
            }
        }
    }
}

@Composable
internal fun YouTubeMusicIntegrationContent(onOpenLogin: (() -> Unit)?) {
    val cookie = Settings.shared.innerTubeCookie
    val connected = GlobalYouTube.innerTube.hasSapCookieAuth()
    var revision by remember { mutableIntStateOf(0) }
    var playlists by remember(cookie) { mutableStateOf<List<PlaylistItem>?>(null) }
    var loadFailed by remember(cookie) { mutableStateOf(false) }

    LaunchedEffect(cookie, connected, revision) {
        if (!connected) return@LaunchedEffect
        loadFailed = false
        try {
            playlists = GlobalYouTubeRepository.instance.youtubeAccountPlaylists()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!connected && onOpenLogin != null) {
            Button(onClick = onOpenLogin) { Text(stringResource(Res.string.youtube_music_sign_in)) }
        }
        if (connected) {
            ProviderLibraryStatus(playlists, loadFailed, retry = { revision++ })
            key(cookie) {
                ProviderPlaylistRows(playlists.orEmpty(), { it.title }) { playlist ->
                    val (title, songs, artwork) = providerPlaylistImporter().loadYouTubePlaylist(playlist.id, playlist.title).getOrThrow()
                    saveProviderPlaylist(title, songs, artwork)
                }
            }
        }
        ProviderPlaylistLinkImport(MusicSearchSource.YOUTUBE_MUSIC)
    }
}

@Composable
internal fun ProviderLibraryStatus(
    items: List<*>?,
    failed: Boolean,
    retry: () -> Unit,
) {
    when {
        failed -> {
            Text(stringResource(Res.string.provider_library_failed), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = retry) { Text(stringResource(Res.string.retry)) }
        }

        items == null -> {
            CircularProgressIndicator()
        }

        items.isEmpty() -> {
            Text(stringResource(Res.string.nothing_to_show))
        }
    }
}

@Composable
internal fun <T> ProviderPlaylistRows(
    items: List<T>,
    title: (T) -> String,
    importPlaylist: suspend (T) -> String,
) {
    if (items.isEmpty()) return
    val scope = rememberCoroutineScope()
    var page by remember(items) { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    Text(stringResource(Res.string.playlists), style = MaterialTheme.typography.titleMedium)
    for (item in items.drop(page * PLAYLISTS_PER_PAGE).take(PLAYLISTS_PER_PAGE)) {
        ListItem(
            headlineContent = { Text(title(item), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            trailingContent = {
                TextButton(
                    enabled = !importing,
                    onClick = {
                        importing = true
                        result = null
                        scope.launch {
                            try {
                                result = importPlaylist(item)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                result = getString(Res.string.provider_import_failed)
                            } finally {
                                importing = false
                            }
                        }
                    },
                ) { Text(stringResource(Res.string.import_playlist)) }
            },
        )
    }
    if (items.size > PLAYLISTS_PER_PAGE) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = page > 0 && !importing, onClick = { page-- }) { Text(stringResource(Res.string.back)) }
            TextButton(enabled = (page + 1) * PLAYLISTS_PER_PAGE < items.size && !importing, onClick = { page++ }) {
                Text(stringResource(Res.string.provider_library_next))
            }
        }
    }
    if (importing) CircularProgressIndicator()
    result?.let { Text(it) }
}

@Composable
internal fun ProviderPlaylistLinkImport(source: MusicSearchSource) {
    val scope = rememberCoroutineScope()
    var link by remember(source) { mutableStateOf("") }
    var importing by remember(source) { mutableStateOf(false) }
    var result by remember(source) { mutableStateOf<String?>(null) }
    OutlinedTextField(
        value = link,
        onValueChange = { link = it },
        label = { Text(stringResource(Res.string.provider_playlist_link)) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !importing,
        singleLine = true,
    )
    OutlinedButton(enabled = link.isNotBlank() && !importing, onClick = {
        val entered = link.trim()
        importing = true
        result = null
        scope.launch {
            try {
                result =
                    when (source) {
                        MusicSearchSource.SOUNDCLOUD -> {
                            val playlist =
                                parseSoundCloudLink(entered) as? YouTubeUrlParser.ParsedUrl.Playlist
                                    ?: error("Invalid SoundCloud playlist URL")
                            val sections =
                                GlobalYouTubeRepository.instance
                                    .getPlaylistResult(
                                        playlist.id,
                                        applyContentFilters = false,
                                        allowOfflineFallback = false,
                                    ).getOrThrow()
                            val details =
                                sections.values
                                    .flatten()
                                    .filterIsInstance<PlaylistItem>()
                                    .first()
                            saveProviderPlaylist(details.title, sections.playlistSongOccurrences(), details.thumbnail)
                        }

                        MusicSearchSource.YOUTUBE_MUSIC -> {
                            check(YouTubeUrlParser.parse(entered) is YouTubeUrlParser.ParsedUrl.Playlist)
                            val (title, songs, artwork) = providerPlaylistImporter().loadYouTubePlaylist(entered).getOrThrow()
                            saveProviderPlaylist(title, songs, artwork)
                        }

                        else -> {
                            error("Unsupported playlist link provider")
                        }
                    }
                link = ""
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                result = getString(Res.string.provider_import_failed)
            } finally {
                importing = false
            }
        }
    }) { Text(stringResource(Res.string.import_playlist)) }
    if (importing) CircularProgressIndicator()
    result?.let { Text(it) }
}

internal fun providerPlaylistImporter(): PlaylistImportManager =
    PlaylistImportManager(KoinPlatform.getKoin().get<MusicDatabase>(), GlobalYouTubeRepository.instance)

internal suspend fun saveProviderPlaylist(
    title: String,
    songs: List<SongItem>,
    cover: String?,
    unavailable: Int = 0,
): String {
    val saved =
        providerPlaylistImporter()
            .importVerbose(
                title,
                songs,
                PlaylistImportManager.Destination.NewLocal,
                coverUrl = cover,
            ).getOrThrow()
    return if (unavailable > 0) {
        getString(Res.string.provider_import_partial, saved.importedSongCount, unavailable)
    } else {
        getString(Res.string.provider_import_finished, saved.importedSongCount)
    }
}

private const val PLAYLISTS_PER_PAGE = 8
