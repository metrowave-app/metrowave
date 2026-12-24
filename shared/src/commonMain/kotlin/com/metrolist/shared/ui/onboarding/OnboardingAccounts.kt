@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.connect
import com.metrolist.shared.generated.resources.import_provider_spotify
import com.metrolist.shared.generated.resources.import_source_youtube_music
import com.metrolist.shared.generated.resources.onboarding_accounts_spotify
import com.metrolist.shared.generated.resources.onboarding_accounts_youtube_music
import com.metrolist.shared.generated.resources.provider_connected
import com.metrolist.shared.generated.resources.spotify_import_error_sign_in_failed
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.spotifyAccount
import com.metrolist.shared.ui.components.GroupedListItem
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.icons.MetrolistIconsBrand
import com.metrolist.shared.ui.settings.SpotifyLoginContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

val hasOnboardingAccount: Boolean
    get() = Settings.shared.innerTubeCookie.isNotBlank() || Settings.shared.spotifySession.isNotBlank()

/** Offers the accounts that personalize Home. Each platform supplies its own sign-in windows. */
@Composable
fun OnboardingAccounts(
    onConnectYouTubeMusic: () -> Unit,
    spotifyLogin: SpotifyLoginContent,
) {
    val scope = rememberCoroutineScope()
    var spotifyLoginOpen by remember { mutableStateOf(false) }
    var spotifyJob by remember { mutableStateOf<Job?>(null) }
    var spotifyBusy by remember { mutableStateOf(false) }
    var spotifyError by remember { mutableStateOf<String?>(null) }
    val signInFailed = stringResource(Res.string.spotify_import_error_sign_in_failed)

    if (spotifyLoginOpen) {
        spotifyLogin(
            spotifyBusy,
            spotifyError,
            { spotifyError = null },
            { cookie ->
                if (!spotifyBusy) {
                    spotifyBusy = true
                    spotifyError = null
                    spotifyJob =
                        scope.launch {
                            try {
                                spotifyAccount.authenticate(cookie)
                                spotifyLoginOpen = false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                spotifyError = signInFailed
                            } finally {
                                spotifyBusy = false
                            }
                        }
                }
            },
            {
                spotifyJob?.cancel()
                spotifyError = null
                spotifyLoginOpen = false
            },
        )
    }

    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        GroupedListItem(index = 0, count = 2) {
            AccountRow(
                icon = MetrolistIconsBrand.YouTubeMusic,
                name = stringResource(Res.string.import_source_youtube_music),
                description = stringResource(Res.string.onboarding_accounts_youtube_music),
                connected = Settings.shared.innerTubeCookie.isNotBlank(),
                onConnect = onConnectYouTubeMusic,
            )
        }
        GroupedListItem(index = 1, count = 2) {
            AccountRow(
                icon = MetrolistIconsBrand.Spotify,
                name = stringResource(Res.string.import_provider_spotify),
                description = stringResource(Res.string.onboarding_accounts_spotify),
                connected = Settings.shared.spotifySession.isNotBlank(),
                onConnect = { spotifyLoginOpen = true },
            )
        }
    }
}

@Composable
private fun AccountRow(
    icon: ImageVector,
    name: String,
    description: String,
    connected: Boolean,
    onConnect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (connected) {
            Icon(
                MetrolistIcons.Filled.Check,
                contentDescription = stringResource(Res.string.provider_connected),
                tint = MaterialTheme.colorScheme.primary,
            )
        } else {
            FilledTonalButton(onClick = onConnect, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.connect)) }
        }
    }
}
