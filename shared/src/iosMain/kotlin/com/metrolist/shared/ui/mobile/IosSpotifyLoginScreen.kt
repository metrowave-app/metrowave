package com.metrolist.shared.ui.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.spotify_library_load_failed
import com.metrolist.shared.generated.resources.spotify_login_title
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import org.jetbrains.compose.resources.stringResource
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSObject
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore

private val spotifyCookieDomains = setOf("spotify.com", "open.spotify.com", "accounts.spotify.com")

private const val SPOTIFY_LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"

@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun IosSpotifyLoginScreen(
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onCookie: (String) -> Unit,
    onClose: () -> Unit,
) {
    var generation by remember { mutableIntStateOf(0) }
    var pageFailed by remember { mutableStateOf(false) }
    val currentCookieCallback by rememberUpdatedState(onCookie)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.spotify_login_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onClose) { Text(stringResource(Res.string.close)) }
                }
                if (busy) CircularProgressIndicator()
                val failure = error ?: if (pageFailed) stringResource(Res.string.spotify_library_load_failed) else null
                if (failure != null) {
                    Text(failure)
                    TextButton(enabled = !busy, onClick = {
                        clearError()
                        pageFailed = false
                        generation++
                    }) { Text(stringResource(Res.string.retry)) }
                }
                key(generation) {
                    val delegate = remember { SpotifyLoginDelegate({ currentCookieCallback(it) }, { pageFailed = true }) }
                    UIKitView(
                        factory = {
                            val configuration =
                                WKWebViewConfiguration().apply {
                                    websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
                                }
                            WKWebView(CGRectMake(0.0, 0.0, 0.0, 0.0), configuration).apply {
                                navigationDelegate = delegate
                                loadRequest(NSURLRequest.requestWithURL(requireNotNull(NSURL.URLWithString(SPOTIFY_LOGIN_URL))))
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = {
                            delegate.active = false
                            it.stopLoading()
                            it.navigationDelegate = null
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class SpotifyLoginDelegate(
    private val onCookie: (String) -> Unit,
    private val onError: () -> Unit,
) : NSObject(),
    WKNavigationDelegateProtocol {
    var active = true

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFinishNavigation: WKNavigation?,
    ) {
        val url = webView.URL ?: return
        if (url.scheme != "https" || url.host !in setOf("open.spotify.com", "accounts.spotify.com")) return
        webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies ->
            val session =
                cookies
                    .orEmpty()
                    .filterIsInstance<NSHTTPCookie>()
                    .firstOrNull {
                        it.name == "sp_dc" &&
                            it.domain.removePrefix(".") in spotifyCookieDomains
                    }?.value
            if (active && !session.isNullOrBlank()) {
                active = false
                onCookie(session)
            }
        }
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFailProvisionalNavigation: WKNavigation?,
        withError: NSError,
    ) {
        if (active && withError.code != -999L) onError()
    }
}
