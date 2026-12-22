package meow.nyx.spotlib

import io.ktor.http.Url
import java.net.CookieManager
import java.net.CookieStore
import java.net.HttpCookie
import java.net.URI

internal actual class SpotifyCookieJar actual constructor() {
    private val store: CookieStore = CookieManager().cookieStore
    private val cookieExemptHosts = setOf("api.spotify.com", "api-partner.spotify.com", "clienttoken.spotify.com")

    actual fun requestCookies(url: Url): String? {
        if (url.host in cookieExemptHosts) return null
        return store
            .get(uri(url))
            .takeIf(List<HttpCookie>::isNotEmpty)
            ?.joinToString("; ") { "${it.name}=${it.value}" }
    }

    actual fun cookieValue(
        url: Url,
        name: String,
    ): String? = store.get(uri(url)).firstOrNull { it.name == name }?.value

    actual fun capture(
        url: Url,
        setCookieHeaders: List<String>,
    ) {
        for (raw in setCookieHeaders) {
            for (cookie in HttpCookie.parse(raw)) {
                if (cookie.path.isNullOrEmpty()) cookie.path = "/"
                if (cookie.domain.isNullOrBlank()) cookie.domain = url.host
                try {
                    store.add(uri(url), cookie)
                } catch (_: IllegalArgumentException) {
                }
            }
        }
    }

    actual fun store(
        url: Url,
        name: String,
        value: String,
    ) {
        val cookie = HttpCookie(name, value)
        cookie.path = "/"
        cookie.domain = url.host
        store.add(uri(url), cookie)
    }

    fun all(): List<HttpCookie> = store.cookies

    actual fun clear() = store.removeAll()

    private fun uri(url: Url): URI = URI("${url.protocol.name}://${url.host}")
}
