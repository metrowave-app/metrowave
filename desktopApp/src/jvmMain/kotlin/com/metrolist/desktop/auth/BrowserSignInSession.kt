package com.metrolist.desktop.auth

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files
import kotlin.concurrent.thread

internal data class BrowserCookie(
    val name: String,
    val value: String,
    val domain: String,
)

/** The `Cookie` header the browser would send to [url]. */
internal fun List<BrowserCookie>.headerFor(url: String): String {
    val host = URI(url).host?.lowercase() ?: return ""
    return filter { cookie ->
        val domain = cookie.domain.lowercase()
        if (domain.startsWith(".")) host == domain.drop(1) || host.endsWith(domain) else host == domain
    }.distinctBy { it.name }
        .joinToString("; ") { "${it.name}=${it.value}" }
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

/**
 * A sign-in window in the user's own Chrome, Edge, Firefox or similar. It runs on a temporary profile, so the
 * app only ever sees what was signed into in that window, and the profile is deleted on [close].
 * Cookies are read over the browser's local debugging port: DevTools for Chromium, WebDriver BiDi for Firefox.
 */
internal class BrowserSignInSession private constructor(
    private val engine: BrowserEngine,
    private val process: Process,
    private val profile: File,
    private val client: HttpClient,
    private val socket: DefaultClientWebSocketSession,
) {
    private val mutex = Mutex()
    private val shutdownHook = Thread { stop(process, profile) }.also(Runtime.getRuntime()::addShutdownHook)
    private var nextId = 0

    suspend fun cookies(): List<BrowserCookie> {
        val method = if (engine == BrowserEngine.FIREFOX) "storage.getCookies" else "Storage.getCookies"
        return call(method).getValue("cookies").jsonArray.map { element ->
            val cookie = element.jsonObject
            val value = cookie.getValue("value")
            BrowserCookie(
                name = cookie.text("name").orEmpty(),
                // BiDi wraps the value as {"type": "string", "value": "..."}.
                value = ((value as? JsonObject)?.get("value") ?: value).jsonPrimitive.content,
                domain = cookie.text("domain").orEmpty(),
            )
        }
    }

    /** False once the user has closed the window. */
    suspend fun isOpen(): Boolean = process.isAlive && runCatchingCancellable { pages().isNotEmpty() } == true

    /** Runs [script] on the first tab whose address starts with [urlPrefix] and returns its string result. */
    suspend fun evaluate(
        urlPrefix: String,
        script: String,
    ): String? {
        val page = pages().firstOrNull { it.second.startsWith(urlPrefix) }?.first ?: return null
        if (engine == BrowserEngine.FIREFOX) {
            val response =
                call("script.evaluate") {
                    put("expression", script)
                    putJsonObject("target") { put("context", page) }
                    put("awaitPromise", false)
                }
            return response["result"]?.jsonObject?.text("value")
        }
        val sessionId =
            call("Target.attachToTarget") {
                put("targetId", page)
                put("flatten", true)
            }.text("sessionId") ?: return null
        return try {
            call("Runtime.evaluate", sessionId) {
                put("expression", script)
                put("returnByValue", true)
            }["result"]?.jsonObject?.text("value")
        } finally {
            runCatchingCancellable { call("Target.detachFromTarget") { put("sessionId", sessionId) } }
        }
    }

    suspend fun close() {
        withContext(NonCancellable + Dispatchers.IO) {
            runCatching { call(if (engine == BrowserEngine.FIREFOX) "browser.close" else "Browser.close") }
            runCatching { client.close() }
            stop(process, profile)
            runCatching { Runtime.getRuntime().removeShutdownHook(shutdownHook) }
        }
    }

    /** Open tabs as (id, url). */
    private suspend fun pages(): List<Pair<String, String>> {
        if (engine == BrowserEngine.FIREFOX) {
            return call("browsingContext.getTree").getValue("contexts").jsonArray.map {
                it.jsonObject.text("context").orEmpty() to it.jsonObject.text("url").orEmpty()
            }
        }
        return call("Target.getTargets")
            .getValue("targetInfos")
            .jsonArray
            .map { it.jsonObject }
            .filter { it.text("type") == "page" }
            .map { it.text("targetId").orEmpty() to it.text("url").orEmpty() }
    }

    private suspend fun call(
        method: String,
        sessionId: String? = null,
        params: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject =
        mutex.withLock {
            val id = ++nextId
            withTimeout(CALL_TIMEOUT_MS) {
                socket.send(
                    buildJsonObject {
                        put("id", id)
                        put("method", method)
                        put("params", buildJsonObject(params))
                        if (sessionId != null) put("sessionId", sessionId)
                    }.toString(),
                )
                var response: JsonObject? = null
                while (response == null) {
                    val frame = socket.incoming.receive() as? Frame.Text ?: continue
                    // Events and replies to timed out calls are skipped.
                    response =
                        Json
                            .parseToJsonElement(frame.readText())
                            .jsonObject
                            .takeIf { (it["id"] as? JsonPrimitive)?.content == id.toString() }
                }
                check("error" !in response) { "The browser rejected $method" }
                response.getValue("result").jsonObject
            }
        }

    companion object {
        suspend fun open(
            browser: InstalledBrowser,
            url: String,
        ): BrowserSignInSession =
            withContext(Dispatchers.IO) {
                val profile = createProfileDirectory(browser)
                var process: Process? = null
                var client: HttpClient? = null
                try {
                    if (browser.engine == BrowserEngine.FIREFOX) profile.resolve("user.js").writeText(FIREFOX_PREFS)
                    val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
                    process =
                        ProcessBuilder(browserSignInCommand(browser, profile, port, url))
                            .redirectErrorStream(true)
                            .start()
                    val endpoint = awaitEndpoint(process)
                    client = HttpClient(CIO) { install(WebSockets) }
                    val address = if (browser.engine == BrowserEngine.FIREFOX) "$endpoint/session" else endpoint
                    val session =
                        BrowserSignInSession(browser.engine, process, profile, client, client.webSocketSession(address))
                    if (browser.engine == BrowserEngine.FIREFOX) {
                        session.call("session.new") { putJsonObject("capabilities") {} }
                    }
                    session
                } catch (error: Throwable) {
                    client?.close()
                    stop(process, profile)
                    throw error
                }
            }

        private suspend fun awaitEndpoint(process: Process): String {
            val endpoint = CompletableDeferred<String>()
            // The output has to be drained for as long as the browser runs, or it blocks on a full pipe.
            thread(isDaemon = true, name = "browser-sign-in-output") {
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        ENDPOINT.find(line)?.let { endpoint.complete(it.groupValues[1]) }
                    }
                }
                endpoint.completeExceptionally(IllegalStateException("The browser closed while starting"))
            }
            return withTimeout(START_TIMEOUT_MS) { endpoint.await() }
        }

        private fun stop(
            process: Process?,
            profile: File,
        ) {
            if (process != null) {
                val children = process.descendants().toList()
                process.destroy()
                if (!process.waitFor(STOP_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly()
                children.forEach { it.destroy() }
            }
            // Browser child processes can hold profile files for a moment after the parent exits.
            repeat(DELETE_ATTEMPTS) {
                if (profile.deleteRecursively()) return
                Thread.sleep(DELETE_RETRY_MS)
            }
        }

        private fun createProfileDirectory(browser: InstalledBrowser): File {
            // Snap browsers have a private /tmp and cannot open a profile outside their own directory.
            val snapName =
                browser.executable
                    .takeIf { it.startsWith("/snap/") }
                    ?.substringAfterLast('/')
            if (snapName != null) {
                val common = File(System.getProperty("user.home"), "snap/$snapName/common")
                if (common.isDirectory) return Files.createTempDirectory(common.toPath(), PROFILE_PREFIX).toFile()
            }
            return Files.createTempDirectory(PROFILE_PREFIX).toFile()
        }

        private val ENDPOINT = Regex("(?:DevTools|WebDriver BiDi) listening on (ws://\\S+)")
        private const val PROFILE_PREFIX = "metrowave-signin-"
        private const val CALL_TIMEOUT_MS = 5_000L
        private const val START_TIMEOUT_MS = 30_000L
        private const val STOP_TIMEOUT_SECONDS = 5L
        private const val DELETE_ATTEMPTS = 10
        private const val DELETE_RETRY_MS = 200L
        private val FIREFOX_PREFS =
            """
            user_pref("browser.aboutwelcome.enabled", false);
            user_pref("browser.shell.checkDefaultBrowser", false);
            user_pref("datareporting.policy.dataSubmissionEnabled", false);
            user_pref("startup.homepage_welcome_url", "");
            user_pref("startup.homepage_welcome_url.additional", "");
            """.trimIndent()
    }
}

internal suspend fun <T> runCatchingCancellable(block: suspend () -> T): T? =
    try {
        block()
    } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
        null
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
