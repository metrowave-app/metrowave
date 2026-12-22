package meow.nyx.spotlib

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.parseServerSetCookieHeader
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CC_SHA1_DIGEST_LENGTH
import platform.CoreCrypto.kCCHmacAlgSHA1

internal actual val spotifyHttpEngine: HttpClientEngine by lazy { Darwin.create() }

@OptIn(ExperimentalForeignApi::class)
internal actual fun spotifyHmacSha1(
    key: ByteArray,
    data: ByteArray,
): ByteArray {
    val result = ByteArray(CC_SHA1_DIGEST_LENGTH)
    key.usePinned { input ->
        data.usePinned { message ->
            result.usePinned { output ->
                CCHmac(
                    kCCHmacAlgSHA1,
                    input.addressOf(0),
                    key.size.toULong(),
                    message.addressOf(0),
                    data.size.toULong(),
                    output.addressOf(0),
                )
            }
        }
    }
    return result
}

internal actual class SpotifyCookieJar actual constructor() {
    private val lock = SynchronizedObject()
    private val cookies = mutableMapOf<String, String>()

    private fun trusted(url: Url): Boolean = url.protocol == URLProtocol.HTTPS && url.host == "open.spotify.com"

    actual fun requestCookies(url: Url): String? =
        synchronized(lock) {
            if (trusted(url) && cookies.isNotEmpty()) cookies.entries.joinToString("; ") { "${it.key}=${it.value}" } else null
        }

    actual fun cookieValue(
        url: Url,
        name: String,
    ): String? =
        synchronized(lock) {
            if (trusted(url)) cookies[name] else null
        }

    actual fun capture(
        url: Url,
        setCookieHeaders: List<String>,
    ) {
        if (!trusted(url)) return
        synchronized(lock) {
            for (raw in setCookieHeaders) {
                val cookie = runCatching { parseServerSetCookieHeader(raw) }.getOrNull() ?: continue
                if (cookie.name !in setOf("sp_t", "sp_dc")) continue
                if (cookie.value.isEmpty()) cookies.remove(cookie.name) else cookies[cookie.name] = cookie.value
            }
        }
    }

    actual fun store(
        url: Url,
        name: String,
        value: String,
    ) {
        if (trusted(url) && name in setOf("sp_t", "sp_dc")) synchronized(lock) { cookies[name] = value }
    }

    actual fun clear(): Boolean = synchronized(lock) { cookies.isNotEmpty().also { cookies.clear() } }
}
