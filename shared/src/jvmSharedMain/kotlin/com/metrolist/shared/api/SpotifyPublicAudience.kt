package com.metrolist.shared.api

import com.metrolist.shared.network.apiOkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class SpotifyPublicAudience(
    val url: String,
    val monthlyListeners: Long?,
    val followers: Long?,
) {
    companion object {
        private val artistLink = Regex("""https://open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?artist/([a-zA-Z0-9]{22})(?![a-zA-Z0-9])""")
        private val monthlyLabel = Regex("""data-testid="monthly-listeners-label"[^>]*>([\d,]+) monthly listeners<""")
        private val followersLabel = Regex(""">([\d,]+)</p>\s*<p\b[^>]*>Followers</p>""")
        private val client by lazy {
            apiOkHttpClient().newBuilder().callTimeout(4, TimeUnit.SECONDS).followRedirects(false).build()
        }

        fun load(description: String?): SpotifyPublicAudience? {
            val artistId =
                artistLink.findAll(description.orEmpty()).map { it.groupValues[1] }.distinct().take(2).toList().singleOrNull()
                    ?: return null
            val url = "https://open.spotify.com/artist/$artistId"
            val request = Request.Builder().url(url).header("Accept-Language", "en").build()
            return try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    val html = response.peekBody(2L * 1024 * 1024).string()
                    val monthlyListeners = monthlyLabel.countIn(html)
                    val followers = followersLabel.countIn(html)
                    if (monthlyListeners == null && followers == null) null else SpotifyPublicAudience(url, monthlyListeners, followers)
                }
            } catch (_: IOException) {
                null
            }
        }

        private fun Regex.countIn(html: String): Long? =
            find(html)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()
    }
}
