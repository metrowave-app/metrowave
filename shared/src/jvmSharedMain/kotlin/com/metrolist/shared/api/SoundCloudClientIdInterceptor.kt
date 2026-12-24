package com.metrolist.shared.api

import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * NewPipe reads the public SoundCloud client ID once and keeps it for the whole process, so every request fails with
 * HTTP 401 after SoundCloud rotates it. This looks up the current ID, retries once and replaces the old ID from then on.
 */
internal class SoundCloudClientIdInterceptor(
    private val now: () -> Long = System::nanoTime,
    private val fetch: () -> String?,
) : Interceptor {
    private val expired = mutableSetOf<String>()
    private var replacement: String? = null
    private var unchangedSince: Long? = null

    @Synchronized
    fun current(id: String): String = replacement?.takeIf { id in expired } ?: id

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val id = request.url.takeIf { it.host == API_HOST }?.queryParameter(PARAMETER) ?: return chain.proceed(request)
        val sent = current(id)
        val response = chain.proceed(if (sent == id) request else request.withClientId(sent))
        if (response.code != 401) return response
        val fresh =
            try {
                refresh(sent)
            } catch (_: IOException) {
                null
            } ?: return response
        response.close()
        return chain.proceed(request.withClientId(fresh))
    }

    @Synchronized
    private fun refresh(rejected: String): String? {
        current(rejected).takeIf { it != rejected }?.let { return it }
        // A 401 with an ID that is still current has another cause, so do not look the ID up for every request.
        unchangedSince?.let { if (now() - it < RECHECK_NANOS) return null }
        val fresh = fetch()
        if (fresh == null || fresh == rejected) {
            unchangedSince = now()
            return null
        }
        unchangedSince = null
        expired += rejected
        expired -= fresh
        replacement = fresh
        return fresh
    }

    private fun Request.withClientId(id: String): Request =
        newBuilder().url(url.newBuilder().setQueryParameter(PARAMETER, id).build()).build()

    private companion object {
        const val API_HOST = "api-v2.soundcloud.com"
        const val PARAMETER = "client_id"
        val RECHECK_NANOS: Long = TimeUnit.MINUTES.toNanos(1)
    }
}

private val scriptSource = Regex("""<script\b[^>]*?\bsrc\s*=\s*["'](https://a-v2\.sndcdn\.com/assets/[^"']+\.js)["']""")
private val publicClientId = Regex("""\bclient_id["']?\s*:\s*["']([a-zA-Z0-9]{32})["']""")

/** Reads the client ID that the SoundCloud website uses now. */
internal fun fetchSoundCloudClientId(client: OkHttpClient): String? {
    fun read(url: String): String? =
        client
            .newCall(
                Request
                    .Builder()
                    .url(url)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .build(),
            ).execute()
            .use { response -> if (response.isSuccessful) response.body.string() else null }

    val home = read("https://soundcloud.com/") ?: return null
    // The script with the ID is usually the last one.
    return scriptSource
        .findAll(home)
        .map { it.groupValues[1] }
        .distinct()
        .toList()
        .asReversed()
        .firstNotNullOfOrNull { script -> read(script)?.let { publicClientId.find(it)?.groupValues?.get(1) } }
}
