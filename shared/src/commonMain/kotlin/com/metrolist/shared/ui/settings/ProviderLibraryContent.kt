@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.api.parseSoundCloudLink
import com.metrolist.shared.api.playlistSongOccurrences
import com.metrolist.shared.api.soundCloudUrl
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_logout
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.import_playlist
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.music_search_source_soundcloud
import com.metrolist.shared.generated.resources.n_track
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.provider_connected
import com.metrolist.shared.generated.resources.provider_import_failed
import com.metrolist.shared.generated.resources.provider_import_finished
import com.metrolist.shared.generated.resources.provider_import_partial
import com.metrolist.shared.generated.resources.provider_library_failed
import com.metrolist.shared.generated.resources.provider_library_next
import com.metrolist.shared.generated.resources.provider_open
import com.metrolist.shared.generated.resources.provider_playlist_count
import com.metrolist.shared.generated.resources.provider_playlist_link
import com.metrolist.shared.generated.resources.provider_save_copy
import com.metrolist.shared.generated.resources.provider_search_playlists
import com.metrolist.shared.generated.resources.provider_search_tracks
import com.metrolist.shared.generated.resources.provider_show_more
import com.metrolist.shared.generated.resources.provider_synced_count
import com.metrolist.shared.generated.resources.refresh
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.soundcloud_hero_description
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
import com.metrolist.shared.playback.shuffledSongs
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.providersync.ProviderSync
import com.metrolist.shared.providersync.SOUNDCLOUD_LIKES_ID
import com.metrolist.shared.providersync.SyncLink
import com.metrolist.shared.providersync.SyncProvider
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayName
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.icons.MetrolistIconsBrand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

@Composable
fun SoundCloudIntegrationContent(
    loginContent: ProviderSessionLoginContent?,
    onDirectLoginFinished: (() -> Unit)? = null,
    onPlay: ((List<SongItem>) -> Unit)? = null,
    replaceSession: Boolean = false,
    showLinkImport: Boolean = false,
    onOpenUrl: ((String) -> Unit)? = null,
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

    Column(
        Modifier.fillMaxWidth().padding(if (directLogin) 0.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
            ProviderHero(
                accent = SoundCloudAccent,
                icon = MetrolistIconsBrand.SoundCloud,
                title = stringResource(Res.string.music_search_source_soundcloud),
                subtitle = stringResource(Res.string.soundcloud_hero_description),
            ) {
                if (loginContent != null) {
                    ProviderPrimaryAction(
                        stringResource(Res.string.soundcloud_sign_in),
                        MetrolistIcons.AutoMirrored.Filled.Login,
                    ) { loginOpen = true }
                }
            }
            if (loginContent != null) {
                Text(stringResource(Res.string.soundcloud_login_note), style = MaterialTheme.typography.bodySmall)
            }
        } else {
            key(token) { SoundCloudLibrary(token, onPlay, onOpenUrl) }
        }
        if (showLinkImport) {
            ProviderPanel { ProviderPlaylistLinkImport(MusicSearchSource.SOUNDCLOUD) }
        }
    }
}

@Composable
private fun SoundCloudLibrary(
    token: String,
    onPlay: ((List<SongItem>) -> Unit)?,
    onOpenUrl: ((String) -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<SoundCloudAccount.Profile?>(null) }
    var playlists by remember { mutableStateOf<List<SoundCloudAccount.AccountPlaylist>?>(null) }
    var likes by remember { mutableStateOf<SoundCloudAccount.PlaylistTracks?>(null) }
    var likedOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<SoundCloudAccount.AccountPlaylist?>(null) }
    var tracks by remember(selected, likedOpen) { mutableStateOf<SoundCloudAccount.PlaylistTracks?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var tracksFailed by remember(selected, likedOpen) { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var updateFailed by remember { mutableStateOf(false) }
    var playlistQuery by remember { mutableStateOf("") }
    var trackQuery by remember(selected, likedOpen) { mutableStateOf("") }
    var shown by remember(selected, likedOpen) { mutableIntStateOf(PROVIDER_PAGE_SIZE) }
    val providerName = stringResource(Res.string.music_search_source_soundcloud)
    val likedName = stringResource(Res.string.liked_songs)
    val importFailed = stringResource(Res.string.provider_import_failed)
    val libraryFailed = stringResource(Res.string.provider_library_failed)
    val accountKey = profile?.id
    val links = ProviderSync.links.filter { it.provider == SyncProvider.SOUNDCLOUD && it.account == accountKey }

    LaunchedEffect(revision) {
        loadFailed = false
        playlists = null
        likes = null
        try {
            profile = SoundCloudAccount.profile(token)
            playlists = SoundCloudAccount.playlists(token)
            ProviderSync.autoSync()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    suspend fun tracksOf(playlist: SoundCloudAccount.AccountPlaylist?): SoundCloudAccount.PlaylistTracks =
        if (playlist == null) {
            likes ?: SoundCloudAccount.accountLikes(token).also { likes = it }
        } else {
            SoundCloudAccount.playlistTracks(token, playlist)
        }

    LaunchedEffect(selected, likedOpen, attempt, revision) {
        if (selected == null && !likedOpen) return@LaunchedEffect
        tracksFailed = false
        try {
            tracks = tracksOf(selected)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            tracksFailed = true
        }
    }

    fun launchOperation(
        failure: String,
        block: suspend () -> Unit,
    ) {
        if (busy) return
        busy = true
        message = null
        failed = false
        scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = failure
                failed = true
            } finally {
                busy = false
            }
        }
    }

    fun linkOf(playlist: SoundCloudAccount.AccountPlaylist?): SyncLink? =
        links.firstOrNull { if (playlist == null) it.liked else !it.liked && it.remoteId == playlist.id }

    fun toggleSync(playlist: SoundCloudAccount.AccountPlaylist?) {
        val link = linkOf(playlist)
        if (link != null) {
            ProviderSync.unlink(link.key)
            return
        }
        val owner = accountKey ?: return
        ProviderSync.sync(
            SyncLink(
                provider = SyncProvider.SOUNDCLOUD,
                account = owner,
                remoteId = playlist?.id ?: SOUNDCLOUD_LIKES_ID,
                name = playlist?.title ?: "$likedName · $providerName",
                liked = playlist == null,
                artwork = playlist?.artwork,
            ),
        )
    }

    fun play(
        playlist: SoundCloudAccount.AccountPlaylist?,
        shuffle: Boolean,
    ) = launchOperation(libraryFailed) {
        val local = linkOf(playlist)?.let { ProviderSync.localSongs(it) }.orEmpty()
        val songs = local.ifEmpty { tracksOf(playlist).songs }
        check(Settings.shared.soundCloudSession == token)
        if (songs.isNotEmpty()) onPlay?.invoke(if (shuffle) songs.shuffledSongs() else songs)
    }

    ProviderHero(
        accent = SoundCloudAccent,
        icon = MetrolistIconsBrand.SoundCloud,
        title = profile?.username ?: providerName,
        subtitle = stringResource(Res.string.provider_connected),
        avatar = profile?.avatar,
        stats =
            listOf(
                stringResource(Res.string.provider_playlist_count, playlists.orEmpty().size),
                stringResource(Res.string.provider_synced_count, links.size),
            ),
    ) {
        if (onPlay != null) {
            ProviderPrimaryAction(likedName, MetrolistIcons.Filled.PlayArrow, enabled = !busy) { play(null, shuffle = false) }
            ProviderAction(stringResource(Res.string.shuffle), MetrolistIcons.Filled.Shuffle, !busy) { play(null, shuffle = true) }
        }
        ProviderAction(stringResource(Res.string.refresh), MetrolistIcons.Outlined.Refresh, !busy) {
            revision++
            SoundCloudAccount.refreshLibrary()
        }
        ProviderAction(stringResource(Res.string.action_logout), MetrolistIcons.AutoMirrored.Filled.Logout) {
            SoundCloudAccount.disconnect()
        }
    }

    if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    message?.let { Text(it, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }

    if (selected == null && !likedOpen) {
        ProviderSyncPanel(SyncProvider.SOUNDCLOUD, providerName, accountKey)
        ProviderCollectionCard(
            title = likedName,
            subtitle = null,
            artwork = null,
            fallback = MetrolistIcons.Filled.Favorite,
            accent = SoundCloudAccent,
            enabled = !busy,
            link = linkOf(null),
            canSync = accountKey != null,
            onOpen = { likedOpen = true },
            onPlay = onPlay?.let { { play(null, shuffle = false) } },
            onShuffle = onPlay?.let { { play(null, shuffle = true) } },
            onToggleSync = { toggleSync(null) },
        )
        val all = playlists.orEmpty()
        if (all.size > PROVIDER_PAGE_SIZE) {
            ProviderSearchField(playlistQuery, stringResource(Res.string.provider_search_playlists)) {
                playlistQuery = it
                shown = PROVIDER_PAGE_SIZE
            }
        }
        val matching = all.filter { it.title.contains(playlistQuery.trim(), ignoreCase = true) }
        matching.take(shown).forEach { playlist ->
            ProviderCollectionCard(
                title = playlist.title,
                subtitle = playlist.trackCount?.let { pluralStringResource(Res.plurals.n_track, it, it) },
                artwork = playlist.artwork,
                fallback = MetrolistIcons.AutoMirrored.Filled.QueueMusic,
                accent = SoundCloudAccent,
                enabled = !busy,
                link = linkOf(playlist),
                canSync = accountKey != null,
                onOpen = { selected = playlist },
                onPlay = onPlay?.let { { play(playlist, shuffle = false) } },
                onShuffle = onPlay?.let { { play(playlist, shuffle = true) } },
                onToggleSync = { toggleSync(playlist) },
            )
        }
        if (matching.size > shown) {
            OutlinedButton(onClick = { shown += PROVIDER_PAGE_SIZE }) { Text(stringResource(Res.string.provider_show_more)) }
        }
        ProviderLibraryStatus(playlists, loadFailed, retry = { revision++ })
        return
    }

    val playlist = selected
    val link = linkOf(playlist)
    val current = tracks
    val loaded = current?.songs.orEmpty()
    ProviderAction(stringResource(Res.string.back), MetrolistIcons.AutoMirrored.Filled.ArrowBack) {
        selected = null
        likedOpen = false
        message = null
        updateFailed = false
    }
    ProviderPanel {
        ProviderArtwork(playlist?.artwork, MetrolistIconsBrand.SoundCloud, SoundCloudAccent, 120.dp)
        Text(playlist?.title ?: likedName, style = MaterialTheme.typography.headlineSmall)
        if (link != null) ProviderSyncStatus(link)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onPlay != null) {
                ProviderPrimaryAction(stringResource(Res.string.play), MetrolistIcons.Filled.PlayArrow, enabled = loaded.isNotEmpty()) {
                    onPlay(loaded)
                }
                ProviderAction(stringResource(Res.string.shuffle), MetrolistIcons.Filled.Shuffle, loaded.isNotEmpty()) {
                    onPlay(loaded.shuffledSongs())
                }
            }
            ProviderSyncButton(link, accountKey != null) { toggleSync(playlist) }
            ProviderAction(
                stringResource(Res.string.provider_save_copy),
                MetrolistIcons.AutoMirrored.Filled.PlaylistAdd,
                !busy && current != null && loaded.isNotEmpty(),
            ) {
                launchOperation(importFailed) {
                    val fresh = tracksOf(playlist)
                    check(Settings.shared.soundCloudSession == token)
                    message = saveProviderPlaylist(playlist?.title ?: likedName, fresh.songs, playlist?.artwork, fresh.unavailable)
                }
            }
            val url = playlist?.item?.id?.let { soundCloudUrl(it) }
            if (onOpenUrl != null && url != null) {
                ProviderAction(stringResource(Res.string.provider_open, providerName), MetrolistIcons.AutoMirrored.Filled.OpenInNew) {
                    onOpenUrl(url)
                }
            }
        }
    }
    if (updateFailed) Text(stringResource(Res.string.soundcloud_like_failed), color = MaterialTheme.colorScheme.error)
    ProviderSearchField(trackQuery, stringResource(Res.string.provider_search_tracks)) {
        trackQuery = it
        shown = PROVIDER_PAGE_SIZE
    }
    val likedIds = remember(likes) { likes?.songs?.mapTo(mutableSetOf(), SongItem::id) }
    val query = trackQuery.trim()
    val matching =
        loaded.withIndex().filter { (_, song) ->
            song.title.contains(query, ignoreCase = true) || song.artists.any { it.displayName.contains(query, ignoreCase = true) }
        }
    matching.take(shown).forEach { (index, song) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                modifier = Modifier.weight(1f),
                enabled = onPlay != null,
                onClick = { onPlay?.invoke(loaded.drop(index)) },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text(song.title, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        song.artists.joinToString { it.displayName },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val trackId = current?.editableIds?.get(song.id)
            if (trackId != null && likedIds != null) {
                val liked = song.id in likedIds
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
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
                                if (likedOpen) tracks = likes
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                updateFailed = true
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(stringResource(if (liked) Res.string.unlike else Res.string.soundcloud_like)) }
            }
        }
    }
    if (matching.size > shown) {
        OutlinedButton(onClick = { shown += PROVIDER_PAGE_SIZE }) { Text(stringResource(Res.string.provider_show_more)) }
    }
    // Like buttons need the liked set, which is only fetched once it is asked for.
    LaunchedEffect(current) {
        if (likes == null && current?.editableIds?.isNotEmpty() == true) {
            try {
                likes = SoundCloudAccount.accountLikes(token)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                updateFailed = true
            }
        }
    }
    ProviderLibraryStatus(current?.songs, tracksFailed, retry = { attempt++ })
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
