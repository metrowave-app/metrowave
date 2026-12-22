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
import androidx.compose.runtime.LaunchedEffect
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
import com.metrolist.shared.api.SOUNDCLOUD_BROWSER_TOKEN_SCRIPT
import com.metrolist.shared.api.SOUNDCLOUD_SIGN_IN_URL
import com.metrolist.shared.api.soundCloudBrowserToken
import com.metrolist.shared.api.soundCloudSignInOrigin
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.soundcloud_login_page_failed
import com.metrolist.shared.generated.resources.soundcloud_sign_in
import com.metrolist.shared.generated.resources.spotify_login_page_failed
import com.metrolist.shared.generated.resources.spotify_login_title
import com.metrolist.shared.generated.resources.spotify_sign_in_again
import com.metrolist.shared.playlistimport.awaitProviderCredentials
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLRequest
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject
import kotlin.coroutines.resume

private val spotifyCookieDomains = setOf("spotify.com", "open.spotify.com")

private const val SPOTIFY_LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"

@Composable
internal fun IosSpotifyLoginScreen(
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onCookie: (String) -> Unit,
    onClose: () -> Unit,
) = IosProviderLoginScreen(false, busy, error, clearError, onCookie, onClose)

@Composable
internal fun IosSoundCloudLoginScreen(
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onToken: (String) -> Unit,
    onClose: () -> Unit,
) = IosProviderLoginScreen(true, busy, error, clearError, onToken, onClose)

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun IosProviderLoginScreen(
    soundCloud: Boolean,
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onCookie: (String) -> Unit,
    onClose: () -> Unit,
) {
    var generation by remember { mutableIntStateOf(0) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WKWebView?>(null) }
    var submittedCookie by remember { mutableStateOf<String?>(null) }
    val currentCookieCallback by rememberUpdatedState(onCookie)
    LaunchedEffect(webView, busy, error, pageError, submittedCookie) {
        val view = webView ?: return@LaunchedEffect
        if (busy || error != null || pageError != null) return@LaunchedEffect
        val cookie =
            awaitProviderCredentials {
                val credential = if (soundCloud) view.readSoundCloudToken() else view.readSpotifyCookie()
                credential?.takeUnless { it == submittedCookie }
            }
        submittedCookie = cookie
        currentCookieCallback(cookie)
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(if (soundCloud) Res.string.soundcloud_sign_in else Res.string.spotify_login_title),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = onClose) { Text(stringResource(Res.string.close)) }
                }
                if (busy) CircularProgressIndicator()
                val failure =
                    error ?: pageError?.let {
                        if (soundCloud) {
                            stringResource(Res.string.soundcloud_login_page_failed)
                        } else {
                            stringResource(Res.string.spotify_login_page_failed, it)
                        }
                    }
                if (failure != null) {
                    Text(failure)
                    TextButton(enabled = !busy, onClick = {
                        if (soundCloud) {
                            webView = null
                            generation++
                        } else if (pageError != null) {
                            webView?.reload()
                        }
                        pageError = null
                        submittedCookie = null
                        clearError()
                    }) { Text(stringResource(Res.string.retry)) }
                    if (error != null && !soundCloud) {
                        TextButton(enabled = !busy, onClick = {
                            webView = null
                            pageError = null
                            submittedCookie = null
                            clearError()
                            generation++
                        }) { Text(stringResource(Res.string.spotify_sign_in_again)) }
                    }
                }
                key(generation) {
                    val delegate = remember { ProviderLoginDelegate(soundCloud) { pageError = it.localizedDescription } }
                    UIKitView(
                        factory = {
                            val configuration =
                                WKWebViewConfiguration().apply {
                                    websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
                                }
                            WKWebView(CGRectMake(0.0, 0.0, 0.0, 0.0), configuration).apply {
                                navigationDelegate = delegate
                                webView = this
                                val loginUrl = if (soundCloud) SOUNDCLOUD_SIGN_IN_URL else SPOTIFY_LOGIN_URL
                                loadRequest(NSURLRequest.requestWithURL(requireNotNull(NSURL.URLWithString(loginUrl))))
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = {
                            it.navigationDelegate = null
                            it.stopLoading()
                            if (webView === it) webView = null
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun WKWebView.readSpotifyCookie(): String? {
    val url = URL ?: return null
    if (url.scheme != "https" || url.host != "open.spotify.com") return null
    return suspendCancellableCoroutine { continuation ->
        configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies ->
            if (continuation.isActive) {
                val session =
                    cookies.orEmpty().filterIsInstance<NSHTTPCookie>().firstNotNullOfOrNull {
                        it.value.takeIf { value ->
                            it.name == "sp_dc" && it.domain.removePrefix(".") in spotifyCookieDomains && value.isNotBlank()
                        }
                    }
                continuation.resume(session)
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun WKWebView.readSoundCloudToken(): String? {
    val page = URL?.absoluteString?.takeIf(::soundCloudSignInOrigin) ?: return null
    val token =
        suspendCancellableCoroutine { continuation ->
            configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies ->
                if (continuation.isActive) {
                    val credential =
                        cookies.orEmpty().filterIsInstance<NSHTTPCookie>().firstNotNullOfOrNull { cookie ->
                            cookie.value
                                .takeIf {
                                    cookie.name == "oauth_token" &&
                                        soundCloudSignInOrigin("https://${cookie.domain.removePrefix(".")}/")
                                }?.let(::soundCloudBrowserToken)
                        }
                    continuation.resume(credential.takeIf { URL?.absoluteString == page })
                }
            }
        }
    if (token != null) return token
    if (URL?.absoluteString != page) return null
    return suspendCancellableCoroutine { continuation ->
        val script =
            "if (location.protocol === 'https:' && location.host === new URL(${Json.encodeToString(page)}).host) " +
                "{ $SOUNDCLOUD_BROWSER_TOKEN_SCRIPT }"
        evaluateJavaScript(script) { result, _ ->
            if (continuation.isActive) {
                continuation.resume(soundCloudBrowserToken(result as? String).takeIf { URL?.absoluteString == page })
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class ProviderLoginDelegate(
    private val soundCloud: Boolean,
    private val onError: (NSError) -> Unit,
) : NSObject(),
    WKNavigationDelegateProtocol {
    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        val url = decidePolicyForNavigationAction.request.URL?.absoluteString
        val trusted = url != null && soundCloudSignInOrigin(url)
        decisionHandler(
            if (!soundCloud || trusted || decidePolicyForNavigationAction.targetFrame?.mainFrame == false) {
                WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            } else {
                WKNavigationActionPolicy.WKNavigationActionPolicyCancel
            },
        )
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFailNavigation: WKNavigation?,
        withError: NSError,
    ) {
        if (withError.code != NSURLErrorCancelled) onError(withError)
    }

    @ObjCSignatureOverride
    override fun webView(
        webView: WKWebView,
        didFailProvisionalNavigation: WKNavigation?,
        withError: NSError,
    ) {
        if (withError.code != NSURLErrorCancelled) onError(withError)
    }
}
