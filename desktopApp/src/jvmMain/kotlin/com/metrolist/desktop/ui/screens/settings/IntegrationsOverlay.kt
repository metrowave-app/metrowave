/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.desktop.ui.screens.settings

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.metrolist.desktop.auth.BrowserSignInDialog
import com.metrolist.desktop.auth.DesktopDiscordLogin
import com.metrolist.desktop.auth.headerFor
import com.metrolist.desktop.auth.rememberSignInBrowser
import com.metrolist.desktop.spotifyimport.SpotifyLoginDialog
import com.metrolist.desktop.state.app.AppState
import com.metrolist.desktop.state.app.UiState
import com.metrolist.desktop.state.playback.DiscordRpcState
import com.metrolist.desktop.state.playback.ListenTogetherState
import com.metrolist.desktop.state.playback.PlayerState
import com.metrolist.desktop.ui.screens.DiscordLoginDialog
import com.metrolist.shared.api.SOUNDCLOUD_SIGN_IN_URL
import com.metrolist.shared.api.soundCloudSessionCookie
import com.metrolist.shared.discord.openDiscordUrl
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.soundcloud_sign_in
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.Dialog
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.settings.IntegrationPlaybackState
import com.metrolist.shared.ui.settings.ProviderSessionLoginContent
import com.metrolist.shared.ui.settings.SettingsPlatform
import com.metrolist.shared.ui.settings.SharedIntegrationsHost
import com.metrolist.shared.ui.settings.SharedIntegrationsScreen
import org.jetbrains.compose.resources.stringResource

private const val SOUNDCLOUD_URL = "https://soundcloud.com"

@Composable
fun IntegrationsOverlay(colorScheme: ColorScheme) {
    val discordLogin = DesktopDiscordLogin.flow
    // There is no built-in SoundCloud window on desktop, so signing in needs an installed browser.
    val soundCloudLogin: ProviderSessionLoginContent? =
        rememberSignInBrowser()?.browser?.let { browser ->
            val content: ProviderSessionLoginContent = { busy, error, clearError, onToken, onClose ->
                BrowserSignInDialog(
                    title = stringResource(Res.string.soundcloud_sign_in),
                    browser = browser,
                    loginUrl = SOUNDCLOUD_SIGN_IN_URL,
                    busy = busy,
                    error = error,
                    extract = { soundCloudSessionCookie(it.cookies().headerFor(SOUNDCLOUD_URL)) },
                    onAuthenticated = onToken,
                    onRetry = clearError,
                    onDismissRequest = onClose,
                )
            }
            content
        }
    val playbackSpeed by PlayerState.player.playbackSpeed.collectAsState()
    val playbackDuration by PlayerState.playbackDuration.collectAsState()
    val close = {
        UiState.showIntegrationsSettings = false
        UiState.integrationsInitialPage = null
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier =
                Modifier
                    .padding(16.dp)
                    .widthIn(max = 1180.dp)
                    .fillMaxWidth()
                    .heightIn(max = 800.dp)
                    .fillMaxHeight(),
            shape = RoundedCornerShape(32.dp),
            colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            SharedIntegrationsScreen(
                host =
                    SharedIntegrationsHost(
                        platform = SettingsPlatform.DESKTOP,
                        spotifyLogin = { busy, error, _, onCookie, onClose ->
                            SpotifyLoginDialog(busy, error != null, onClose, onCookie)
                        },
                        soundCloudLogin = soundCloudLogin,
                        onPlayProviderSongs = { tracks -> tracks.firstOrNull()?.let { PlayerState.playTrack(it, tracks) } },
                        onClose = close,
                        initialPage = UiState.integrationsInitialPage,
                        playbackPosition = PlayerState.playbackPosition,
                        currentPositionMs = PlayerState::currentMediaPositionMs,
                        playback =
                            PlayerState.currentTrack?.let { song ->
                                IntegrationPlaybackState(
                                    song = song,
                                    artworkUrl = PlayerState.currentArtworkUrl,
                                    artistArtworkUrl = song.artists.firstOrNull()?.thumbnail,
                                    durationMs = playbackDuration,
                                    isPlaying = PlayerState.isPlaying,
                                    playbackSpeed = playbackSpeed,
                                )
                            },
                        onStartDiscordLogin = discordLogin::start,
                        discordLoginInProgress = discordLogin.session != null || discordLogin.exchanging,
                        onDiscordSettingsChanged = {
                            DiscordRpcState.discordRpcEnabled = Settings.shared.enableDiscordIntegration
                            DiscordRpcState.updateDiscordRpc()
                        },
                        deviceConnect = rememberDeviceConnectSettingsHost(),
                        listenTogetherManager = ListenTogetherState.listenTogetherManager,
                        onOpenUrl = { openDiscordUrl(it, null) },
                        onCopyText = { _, text -> AppState.copyToClipboard(text) },
                    ),
            )
        }
    }

    PopupContent(discordLogin.session) { session ->
        DiscordLoginDialog(
            session = session,
            onDismissRequest = discordLogin::cancel,
            onComplete = discordLogin::cancel,
        )
    }
}
