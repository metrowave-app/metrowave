package com.metrolist.shared.api

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class SoundCloudClientIdInterceptorTest {
    private val sent = mutableListOf<String?>()
    private var accepted = "new"

    private fun client(interceptor: Interceptor) =
        OkHttpClient
            .Builder()
            .addInterceptor(interceptor)
            .addInterceptor { chain ->
                val id = chain.request().url.queryParameter("client_id")
                sent += id
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (id == accepted) 200 else 401)
                    .message("")
                    .body("{}".toResponseBody())
                    .build()
            }.build()

    private fun OkHttpClient.status(
        id: String,
        host: String = "api-v2.soundcloud.com",
    ) = newCall(Request.Builder().url("https://$host/resolve?url=a%2Fb&client_id=$id").build()).execute().use { it.code }

    @Test
    fun rotatedIdIsReplacedOnceAndRememberedForLaterRequests() {
        var lookups = 0
        val ids =
            SoundCloudClientIdInterceptor {
                lookups++
                accepted
            }
        val client = client(ids)
        assertEquals(200, client.status("old"))
        assertEquals(200, client.status("old"))
        assertEquals(listOf<String?>("old", "new", "new"), sent)
        assertEquals("new", ids.current("old"))
        accepted = "newer"
        assertEquals(200, client.status("old"))
        assertEquals("newer", ids.current("old"))
        assertEquals("newer", ids.current("new"))
        assertEquals(2, lookups)
    }

    @Test
    fun unchangedIdKeepsTheErrorAndLimitsLookups() {
        var time = 0L
        var lookups = 0
        val client =
            client(
                SoundCloudClientIdInterceptor({ time }) {
                    lookups++
                    "old"
                },
            )
        assertEquals(401, client.status("old"))
        assertEquals(401, client.status("old"))
        assertEquals(1, lookups)
        time = TimeUnit.MINUTES.toNanos(1)
        assertEquals(401, client.status("old"))
        assertEquals(2, lookups)
    }

    @Test
    fun failedLookupAndOtherHostsKeepTheOriginalResponse() {
        assertEquals(401, client(SoundCloudClientIdInterceptor { throw IOException("offline") }).status("old"))
        assertEquals(401, client(SoundCloudClientIdInterceptor { error("unexpected lookup") }).status("old", "example.com"))
    }
}
