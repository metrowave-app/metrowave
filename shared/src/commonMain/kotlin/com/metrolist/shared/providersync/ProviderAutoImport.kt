package com.metrolist.shared.providersync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.delay

/** Placed once at each app root: imports a library as soon as its account signs in. */
@Composable
fun ProviderAutoImport() {
    LaunchedEffect(
        Settings.shared.spotifySession,
        Settings.shared.soundCloudSession,
        Settings.shared.innerTubeCookie,
        Settings.shared.accountChannelHandle,
        Settings.shared.accountEmail,
    ) {
        // Sign-in writes several values one after another.
        delay(2_000)
        ProviderSync.importNewAccounts()
        ProviderSync.autoSync()
    }
}
