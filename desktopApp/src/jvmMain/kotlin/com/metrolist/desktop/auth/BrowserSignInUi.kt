@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.desktop.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.browser_sign_in_built_in
import com.metrolist.shared.generated.resources.browser_sign_in_closed
import com.metrolist.shared.generated.resources.browser_sign_in_waiting
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.discord_open_browser_again
import com.metrolist.shared.playlistimport.awaitProviderCredentials
import com.metrolist.shared.ui.components.AlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

internal class SignInBrowserLookup(
    val browser: InstalledBrowser?,
)

/** Null while the installed browsers are still being looked up. */
@Composable
internal fun rememberSignInBrowser(preferChromium: Boolean = false): SignInBrowserLookup? {
    val lookup by produceState<SignInBrowserLookup?>(null, preferChromium) {
        value = withContext(Dispatchers.IO) { SignInBrowserLookup(findSignInBrowser(preferChromium)) }
    }
    return lookup
}

internal class BrowserSignInState {
    var closed by mutableStateOf(false)
    var attempt by mutableIntStateOf(0)
        private set

    fun retry() {
        closed = false
        attempt++
    }
}

/** Opens [loginUrl] in [browser] and polls [extract] until it returns the credentials. */
@Composable
internal fun <T : Any> rememberBrowserSignIn(
    browser: InstalledBrowser,
    loginUrl: String,
    extract: suspend (BrowserSignInSession) -> T?,
    onAuthenticated: (T) -> Unit,
): BrowserSignInState {
    val state = remember(browser, loginUrl) { BrowserSignInState() }
    val currentExtract by rememberUpdatedState(extract)
    val currentOnAuthenticated by rememberUpdatedState(onAuthenticated)

    LaunchedEffect(state, state.attempt) {
        val credentials =
            runCatchingCancellable {
                val session = BrowserSignInSession.open(browser, loginUrl)
                try {
                    // Unit stands for "the window was closed"; it ends the polling.
                    awaitProviderCredentials<Any> {
                        runCatchingCancellable { currentExtract(session) } ?: Unit.takeUnless { session.isOpen() }
                    }
                } finally {
                    session.close()
                }
            }
        if (credentials == null || credentials == Unit) {
            state.closed = true
        } else {
            @Suppress("UNCHECKED_CAST")
            currentOnAuthenticated(credentials as T)
        }
    }
    return state
}

@Composable
internal fun BrowserSignInStatus(
    browser: InstalledBrowser,
    state: BrowserSignInState,
    busy: Boolean = false,
    error: String? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (busy || (!state.closed && error == null)) LoadingIndicator()
        val message = if (state.closed) Res.string.browser_sign_in_closed else Res.string.browser_sign_in_waiting
        Text(stringResource(message, browser.displayName))
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun <T : Any> BrowserSignInDialog(
    title: String,
    browser: InstalledBrowser,
    loginUrl: String,
    extract: suspend (BrowserSignInSession) -> T?,
    onAuthenticated: (T) -> Unit,
    onDismissRequest: () -> Unit,
    onUseBuiltIn: (() -> Unit)? = null,
    busy: Boolean = false,
    error: String? = null,
    onRetry: () -> Unit = {},
) {
    val state = rememberBrowserSignIn(browser, loginUrl, extract, onAuthenticated)
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(title) },
        text = { BrowserSignInStatus(browser, state, busy, error) },
        confirmButton = {
            TextButton(
                onClick = {
                    onRetry()
                    state.retry()
                },
                enabled = !busy && (state.closed || error != null),
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.discord_open_browser_again)) }
        },
        dismissButton = {
            if (onUseBuiltIn != null) {
                TextButton(onClick = onUseBuiltIn, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.browser_sign_in_built_in))
                }
            }
            TextButton(onClick = onDismissRequest, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
