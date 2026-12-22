package com.metrolist.shared.api

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private const val SOUNDCLOUD_API_HOST = "api-v2.soundcloud.com"
internal const val SOUNDCLOUD_API = "https://$SOUNDCLOUD_API_HOST"

internal fun soundCloudApiUrl(value: String): Url? =
    runCatching { Url(value) }.getOrNull()?.takeIf {
        it.protocol == URLProtocol.HTTPS && it.host == SOUNDCLOUD_API_HOST && it.port == 443 && it.user == null && it.password == null
    }

private val scriptSource = Regex("""<script\b[^>]*?\bsrc\s*=\s*["'](https://a-v2\.sndcdn\.com/assets/[^"']+\.js)["']""")
private val publicClientId = Regex("""\bclient_id["']?\s*:\s*["']([a-zA-Z0-9]{32})["']""")

internal class SoundCloudWebClient(
    private val http: HttpClient,
) {
    private val lock = Mutex()
    private var cachedClientId: String? = null

    internal suspend fun clientId(expired: String? = null): String =
        lock.withLock {
            cachedClientId?.takeIf { it != expired }?.let { return@withLock it }
            val home = http.get("https://soundcloud.com/")
            check(home.status.isSuccess()) { "SoundCloud HTTP ${home.status.value}" }
            val html = home.bodyAsText()
            val scripts =
                scriptSource
                    .findAll(html)
                    .map { it.groupValues[1] }
                    .distinct()
                    .toList()
            for (script in scripts.asReversed()) {
                val response = http.get(script)
                if (!response.status.isSuccess()) continue
                val key = publicClientId.find(response.bodyAsText())?.groupValues?.get(1) ?: continue
                cachedClientId = key
                return@withLock key
            }
            error("SoundCloud web client identifier unavailable")
        }

    suspend fun get(
        url: String,
        vararg parameters: Pair<String, String>,
    ): JsonElement {
        val endpoint = requireNotNull(soundCloudApiUrl(url))
        var client = clientId()
        repeat(2) { attempt ->
            val request = URLBuilder(endpoint)
            parameters.forEach { (name, value) -> request.parameters[name] = value }
            request.parameters["client_id"] = client
            val response = http.get(request.build())
            if (response.status.isSuccess()) return Json.parseToJsonElement(response.bodyAsText())
            if (attempt == 0 && response.status.value == 401) {
                client = clientId(expired = client)
            } else {
                error("SoundCloud HTTP ${response.status.value}")
            }
        }
        error("SoundCloud request failed")
    }
}
