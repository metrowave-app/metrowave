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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.metrolist.shared.api.SoundCloudAccount
import com.metrolist.shared.api.soundCloudUrl
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_logout
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.import_source_youtube_music
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.music_search_source_soundcloud
import com.metrolist.shared.generated.resources.n_track
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.provider_connected
import com.metrolist.shared.generated.resources.provider_import_failed
import com.metrolist.shared.generated.resources.provider_library_failed
import com.metrolist.shared.generated.resources.provider_open
import com.metrolist.shared.generated.resources.provider_playlist_count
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
import com.metrolist.shared.generated.resources.youtube_music_hero_description
import com.metrolist.shared.generated.resources.youtube_music_sign_in
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.shuffledSongs
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.providersync.ProviderSync
import com.metrolist.shared.providersync.SOUNDCLOUD_LIKES_ID
import com.metrolist.shared.providersync.SyncLink
import com.metrolist.shared.providersync.SyncProvider
import com.metrolist.shared.providersync.YOUTUBE_LIKES_ID
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayName
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.icons.MetrolistIconsBrand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

@Composable
fun SoundCloudIntegrationContent(
    loginContent: ProviderSessionLoginContent?,
    onDirectLoginFinished: (() -> Unit)? = null,
    onPlay: ((List<SongItem>) -> Unit)? = null,
    replaceSession: Boolean = false,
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
internal fun YouTubeMusicIntegrationContent(
    onOpenLogin: (() -> Unit)?,
    onPlay: (List<SongItem>) -> Unit,
    onOpenUrl: ((String) -> Unit)?,
) {
    val cookie = Settings.shared.innerTubeCookie
    val account = ProviderSync.youtubeAccountKey()
    val connected = GlobalYouTube.innerTube.hasSapCookieAuth()
    val providerName = stringResource(Res.string.import_source_youtube_music)
    val likedName = stringResource(Res.string.liked_songs)
    val libraryFailed = stringResource(Res.string.provider_library_failed)
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var playlists by remember(cookie) { mutableStateOf<List<PlaylistItem>?>(null) }
    var loadFailed by remember(cookie) { mutableStateOf(false) }
    var playFailed by remember(cookie) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var shown by remember(cookie) { mutableIntStateOf(PROVIDER_PAGE_SIZE) }
    val links = ProviderSync.links.filter { it.provider == SyncProvider.YOUTUBE_MUSIC && it.account == account }

    LaunchedEffect(cookie, connected, revision) {
        if (!connected) return@LaunchedEffect
        loadFailed = false
        try {
            playlists = GlobalYouTubeRepository.instance.youtubeAccountPlaylists().filterNot { it.id == YOUTUBE_LIKES_ID }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    fun play(
        id: String,
        shuffle: Boolean,
    ) {
        if (busy) return
        busy = true
        playFailed = false
        scope.launch {
            try {
                val local = links.firstOrNull { it.remoteId == id }?.let { ProviderSync.localSongs(it) }.orEmpty()
                val songs =
                    local.ifEmpty {
                        providerPlaylistImporter()
                            .loadYouTubePlaylist("https://music.youtube.com/playlist?list=$id")
                            .getOrThrow()
                            .second
                    }
                onPlay(if (shuffle) songs.shuffledSongs() else songs)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                playFailed = true
            } finally {
                busy = false
            }
        }
    }

    @Composable
    fun card(
        id: String,
        title: String,
        artwork: String?,
        liked: Boolean,
    ) {
        val link = links.firstOrNull { it.remoteId == id }
        ProviderCollectionCard(
            title = title,
            subtitle = null,
            artwork = artwork,
            fallback = if (liked) MetrolistIcons.Filled.Favorite else MetrolistIcons.AutoMirrored.Filled.QueueMusic,
            accent = YouTubeMusicAccent,
            enabled = !busy,
            link = link,
            canSync = account != null,
            onOpen = { play(id, shuffle = false) },
            onPlay = { play(id, shuffle = false) },
            onShuffle = { play(id, shuffle = true) },
            onToggleSync = {
                if (link != null) {
                    ProviderSync.unlink(link.key)
                } else if (account != null) {
                    val name = if (liked) "$likedName · $providerName" else title
                    ProviderSync.sync(SyncLink(SyncProvider.YOUTUBE_MUSIC, account, id, name, liked, artwork))
                }
            },
        )
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProviderHero(
            accent = YouTubeMusicAccent,
            icon = MetrolistIconsBrand.YouTubeMusic,
            title = Settings.shared.accountName.takeIf { connected && it.isNotBlank() } ?: providerName,
            subtitle =
                stringResource(if (connected) Res.string.provider_connected else Res.string.youtube_music_hero_description),
            avatar = Settings.shared.accountThumbnail.takeIf { connected && it.isNotBlank() },
            stats =
                if (connected) {
                    listOf(
                        stringResource(Res.string.provider_playlist_count, playlists.orEmpty().size),
                        stringResource(Res.string.provider_synced_count, links.size),
                    )
                } else {
                    emptyList()
                },
        ) {
            if (!connected) {
                if (onOpenLogin != null) {
                    ProviderPrimaryAction(
                        stringResource(Res.string.youtube_music_sign_in),
                        MetrolistIcons.AutoMirrored.Filled.Login,
                        onClick = onOpenLogin,
                    )
                }
            } else {
                ProviderAction(stringResource(Res.string.refresh), MetrolistIcons.Outlined.Refresh, !busy) { revision++ }
                if (onOpenUrl != null) {
                    ProviderAction(stringResource(Res.string.provider_open, providerName), MetrolistIcons.AutoMirrored.Filled.OpenInNew) {
                        onOpenUrl("https://music.youtube.com/library/playlists")
                    }
                }
            }
        }
        if (!connected) return@Column

        if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        if (playFailed) Text(libraryFailed, color = MaterialTheme.colorScheme.error)
        ProviderSyncPanel(SyncProvider.YOUTUBE_MUSIC, providerName, account)
        card(YOUTUBE_LIKES_ID, likedName, null, liked = true)
        playlists.orEmpty().take(shown).forEach { card(it.id, it.title, it.thumbnail, liked = false) }
        if (playlists.orEmpty().size > shown) {
            OutlinedButton(onClick = { shown += PROVIDER_PAGE_SIZE }) { Text(stringResource(Res.string.provider_show_more)) }
        }
        ProviderLibraryStatus(playlists, loadFailed, retry = { revision++ })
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

internal fun providerPlaylistImporter(): PlaylistImportManager =
    PlaylistImportManager(KoinPlatform.getKoin().get<MusicDatabase>(), GlobalYouTubeRepository.instance)
