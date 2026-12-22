package com.metrolist.android.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.metrolist.android.playback.LocalPlayerConnection
import com.metrolist.android.playlistimport.ProviderLoginWindow
import com.metrolist.android.spotifyimport.SpotifyLoginScreen
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.soundcloud_sign_in
import com.metrolist.shared.generated.resources.soundcloud_token_label
import com.metrolist.shared.generated.resources.token_login_sensitive_warning_generic
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.settings.SoundCloudIntegrationContent
import com.metrolist.shared.ui.settings.SpotifyIntegrationContent
import com.metrolist.shared.utils.BlockScreenshots
import org.jetbrains.compose.resources.stringResource

internal enum class LibraryAccount { Login, Token, SoundCloud, Spotify }

@Composable
internal fun LibraryAccountWindow(
    account: LibraryAccount,
    close: () -> Unit,
) {
    val player = LocalPlayerConnection.current
    val play: (List<SongItem>) -> Unit = { songs ->
        player?.playQueue(songs, finite = true)
        close()
    }
    if (account == LibraryAccount.Login || account == LibraryAccount.Token) {
        var manual by remember { mutableStateOf(account == LibraryAccount.Token) }
        SoundCloudIntegrationContent(
            onDirectLoginFinished = close,
            replaceSession = account == LibraryAccount.Token,
            loginContent = { busy, error, clear, submit, dismiss ->
                if (manual) {
                    BlockScreenshots()
                    ProviderLoginWindow(dismiss) {
                        var token by remember { mutableStateOf("") }
                        AccountColumn(dismiss) {
                            Text(stringResource(Res.string.token_login_sensitive_warning_generic))
                            OutlinedTextField(
                                value = token,
                                onValueChange = {
                                    token = it
                                    clear()
                                },
                                label = { Text(stringResource(Res.string.soundcloud_token_label)) },
                                enabled = !busy,
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                isError = error != null,
                            )
                            error?.let { Text(it) }
                            Button(enabled = !busy && token.isNotBlank(), onClick = { submit(token.trim()) }) {
                                Text(stringResource(Res.string.soundcloud_sign_in))
                            }
                        }
                    }
                } else {
                    SoundCloudLoginScreen(busy, error, clear, submit, dismiss, onManualLogin = {
                        clear()
                        manual = true
                    })
                }
            },
        )
        return
    }
    if (account == LibraryAccount.SoundCloud && Settings.shared.soundCloudSession.isBlank()) {
        LaunchedEffect(Unit) { close() }
        return
    }
    ProviderLoginWindow(close) {
        AccountColumn(close) {
            if (account == LibraryAccount.Spotify) {
                SpotifyIntegrationContent(
                    loginContent = { busy, error, clear, submit, dismiss -> SpotifyLoginScreen(busy, error, clear, submit, dismiss) },
                    onPlay = play,
                )
            } else {
                SoundCloudIntegrationContent(loginContent = null, onPlay = play)
            }
        }
    }
}

@Composable
private fun AccountColumn(
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = close) { Text(stringResource(Res.string.close)) }
        content()
    }
}
