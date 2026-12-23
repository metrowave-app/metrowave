package com.metrolist.android.ui.screens.settings

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrolist.android.playlistimport.ProviderLoginWindow
import com.metrolist.shared.api.SOUNDCLOUD_BROWSER_TOKEN_SCRIPT
import com.metrolist.shared.api.SOUNDCLOUD_SIGN_IN_URL
import com.metrolist.shared.api.soundCloudBrowserToken
import com.metrolist.shared.api.soundCloudSessionCookie
import com.metrolist.shared.api.soundCloudSignInOrigin
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.soundcloud_login_page_failed
import com.metrolist.shared.generated.resources.soundcloud_sign_in
import com.metrolist.shared.generated.resources.soundcloud_token_login
import com.metrolist.shared.playlistimport.awaitProviderCredentials
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.utils.BlockScreenshots
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource
import kotlin.coroutines.resume

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoundCloudLoginScreen(
    busy: Boolean,
    error: String?,
    onClearError: () -> Unit,
    onToken: (String) -> Unit,
    onClose: () -> Unit,
    onManualLogin: (() -> Unit)? = null,
) {
    BlockScreenshots()
    val currentOnToken by rememberUpdatedState(onToken)
    var view by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var pageFailed by remember { mutableStateOf(false) }

    LaunchedEffect(view, busy, error, loading, pageFailed) {
        val webView = view ?: return@LaunchedEffect
        if (busy || error != null || loading || pageFailed) return@LaunchedEffect
        currentOnToken(awaitProviderCredentials { webView.readSoundCloudToken() })
    }

    ProviderLoginWindow(onDismissRequest = onClose) {
        Scaffold(
            bottomBar = {
                if (onManualLogin != null) {
                    TextButton(enabled = !busy, onClick = onManualLogin, modifier = Modifier.navigationBarsPadding()) {
                        Text(stringResource(Res.string.soundcloud_token_login))
                    }
                }
            },
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(Res.string.soundcloud_sign_in)) },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.back))
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            view = this
                            CookieManager.getInstance().setAcceptCookie(true)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            webChromeClient = WebChromeClient()
                            webViewClient =
                                object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView,
                                        request: WebResourceRequest,
                                    ): Boolean = request.isForMainFrame && !soundCloudSignInOrigin(request.url.toString())

                                    override fun onPageStarted(
                                        view: WebView,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?,
                                    ) {
                                        loading = true
                                        pageFailed = false
                                        if (url != null && !soundCloudSignInOrigin(url)) {
                                            view.stopLoading()
                                            pageFailed = true
                                            loading = false
                                        }
                                    }

                                    override fun onPageFinished(
                                        view: WebView,
                                        url: String?,
                                    ) {
                                        loading = false
                                    }

                                    override fun onReceivedError(
                                        view: WebView,
                                        request: WebResourceRequest,
                                        error: WebResourceError,
                                    ) {
                                        if (request.isForMainFrame) {
                                            pageFailed = true
                                            loading = false
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView,
                                        request: WebResourceRequest,
                                        errorResponse: WebResourceResponse,
                                    ) {
                                        if (request.isForMainFrame) {
                                            pageFailed = true
                                            loading = false
                                        }
                                    }
                                }
                            loadSoundCloudSignIn()
                        }
                    },
                    onRelease = { webView ->
                        webView.stopLoading()
                        webView.destroy()
                    },
                )
                when {
                    busy || loading -> {
                        ContainedLoadingIndicator(Modifier.align(Alignment.Center))
                    }

                    pageFailed || error != null -> {
                        Column(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                            Text(error ?: stringResource(Res.string.soundcloud_login_page_failed))
                            TextButton(
                                onClick = {
                                    loading = true
                                    pageFailed = false
                                    onClearError()
                                    view?.loadSoundCloudSignIn()
                                },
                            ) { Text(stringResource(Res.string.retry)) }
                        }
                    }
                }
            }
        }
        BackHandler {
            val webView = view
            if (!busy && webView?.canGoBack() == true) webView.goBack() else onClose()
        }
    }
}

// The WebView cookie store outlives app sign-out, so a leftover token would sign the previous account back in.
private fun WebView.loadSoundCloudSignIn() {
    val cookies = CookieManager.getInstance()
    val storage = WebStorage.getInstance()
    soundCloudOrigins.forEach(storage::deleteOrigin)
    val expired =
        soundCloudOrigins.flatMap { origin ->
            cookies
                .getCookie(origin)
                .orEmpty()
                .split(';')
                .map { it.substringBefore('=').trim() }
                .filter(String::isNotEmpty)
                .flatMap { name ->
                    val expiry = "$name=; Max-Age=0; Path=/; Secure"
                    listOf(origin to expiry, origin to "$expiry; Domain=.soundcloud.com")
                }
        }
    var pending = expired.size
    if (pending == 0) loadUrl(SOUNDCLOUD_SIGN_IN_URL)
    expired.forEach { (origin, cookie) ->
        cookies.setCookie(origin, cookie) {
            if (--pending == 0) loadUrl(SOUNDCLOUD_SIGN_IN_URL)
        }
    }
}

private val soundCloudOrigins =
    listOf("https://soundcloud.com", "https://secure.soundcloud.com", "https://m.soundcloud.com", "https://www.soundcloud.com")

private suspend fun WebView.readSoundCloudToken(): String? {
    val page = url?.takeIf(::soundCloudSignInOrigin) ?: return null
    val cookies = CookieManager.getInstance()
    soundCloudSessionCookie(cookies.getCookie(page))?.let { return it }
    soundCloudSessionCookie(cookies.getCookie(SOUNDCLOUD_SIGN_IN_URL))?.let { return it }
    return suspendCancellableCoroutine { continuation ->
        // Recheck the origin in JavaScript as navigation may start before evaluation runs.
        val script =
            "if (location.protocol === 'https:' && location.host === new URL(${Json.encodeToString(page)}).host) " +
                "{ $SOUNDCLOUD_BROWSER_TOKEN_SCRIPT }"
        evaluateJavascript(script) { value ->
            if (continuation.isActive) {
                val token =
                    if (url == page) {
                        soundCloudBrowserToken(runCatching { Json.decodeFromString<String?>(value) }.getOrNull())
                    } else {
                        null
                    }
                continuation.resume(token)
            }
        }
    }
}
