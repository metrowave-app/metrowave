package com.metrolist.shared.providersync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LifecycleStartEffect
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Placed once at each app root: syncs whenever the app comes to the front or an account signs in. */
@Composable
fun ProviderAutoImport() {
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(
        Settings.shared.spotifySession,
        Settings.shared.soundCloudSession,
        Settings.shared.innerTubeCookie,
        Settings.shared.accountChannelHandle,
        Settings.shared.accountEmail,
    ) {
        val job =
            scope.launch {
                // Sign-in writes several values one after another.
                delay(2_000)
                ProviderSync.syncAll()
                ProviderSync.importNewCollections()
            }
        onStopOrDispose { job.cancel() }
    }
}
