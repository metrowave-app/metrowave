package com.metrolist.desktop.auth

import com.metrolist.shared.utils.OsUtil
import java.io.File
import java.util.concurrent.TimeUnit

internal enum class BrowserEngine { CHROMIUM, FIREFOX }

/** Browsers that can be driven for sign-in, in the order they are tried when the default one cannot. */
internal enum class SignInBrowser(
    val displayName: String,
    val engine: BrowserEngine,
    val linuxCommands: List<String>,
    val windowsPaths: List<String>,
    val macExecutable: String,
    private val defaultHints: List<String>,
) {
    CHROME(
        "Google Chrome",
        BrowserEngine.CHROMIUM,
        listOf("google-chrome", "google-chrome-stable"),
        listOf("Google\\Chrome\\Application\\chrome.exe"),
        "Google Chrome.app/Contents/MacOS/Google Chrome",
        listOf("google-chrome", "chromehtml", "com.google.chrome"),
    ),
    FIREFOX(
        "Firefox",
        BrowserEngine.FIREFOX,
        listOf("firefox", "firefox-esr"),
        listOf("Mozilla Firefox\\firefox.exe"),
        "Firefox.app/Contents/MacOS/firefox",
        listOf("firefox", "org.mozilla.firefox"),
    ),
    EDGE(
        "Microsoft Edge",
        BrowserEngine.CHROMIUM,
        listOf("microsoft-edge", "microsoft-edge-stable"),
        listOf("Microsoft\\Edge\\Application\\msedge.exe"),
        "Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
        listOf("microsoft-edge", "msedgehtm", "com.microsoft.edgemac"),
    ),
    BRAVE(
        "Brave",
        BrowserEngine.CHROMIUM,
        listOf("brave-browser", "brave"),
        listOf("BraveSoftware\\Brave-Browser\\Application\\brave.exe"),
        "Brave Browser.app/Contents/MacOS/Brave Browser",
        listOf("brave-browser", "bravehtml", "com.brave.browser"),
    ),
    CHROMIUM(
        "Chromium",
        BrowserEngine.CHROMIUM,
        listOf("chromium", "chromium-browser"),
        listOf("Chromium\\Application\\chrome.exe"),
        "Chromium.app/Contents/MacOS/Chromium",
        listOf("chromium", "org.chromium.chromium"),
    ),
    ;

    /** [identifier] is a Linux desktop file name, a Windows ProgId or a macOS bundle id. */
    fun matches(identifier: String): Boolean = defaultHints.any { identifier.lowercase().startsWith(it) }
}

internal data class InstalledBrowser(
    val displayName: String,
    val engine: BrowserEngine,
    val executable: String,
)

/**
 * The default browser if it can be used, otherwise the first installed one. Null when there is none, for
 * example when only Safari is installed. [preferChromium] is for sites that refuse a debuggable Firefox.
 */
internal fun findSignInBrowser(preferChromium: Boolean = false): InstalledBrowser? {
    val defaultIdentifier = runCatching { defaultBrowserIdentifier() }.getOrNull()
    val ordered =
        SignInBrowser.entries
            .sortedByDescending { defaultIdentifier != null && it.matches(defaultIdentifier) }
            .sortedByDescending { preferChromium && it.engine == BrowserEngine.CHROMIUM }
    return ordered.firstNotNullOfOrNull { browser ->
        findExecutable(browser)?.let { InstalledBrowser(browser.displayName, browser.engine, it) }
    }
}

internal fun browserSignInCommand(
    browser: InstalledBrowser,
    profile: File,
    port: Int,
    url: String,
): List<String> =
    when (browser.engine) {
        BrowserEngine.CHROMIUM -> {
            listOf(
                browser.executable,
                "--user-data-dir=${profile.absolutePath}",
                // A literal port: asking for port 0 marks the browser as automated, which sign-in pages reject.
                "--remote-debugging-port=$port",
                "--no-first-run",
                "--no-default-browser-check",
                "--new-window",
                url,
            )
        }

        BrowserEngine.FIREFOX -> {
            buildList {
                add(browser.executable)
                if (OsUtil.isWindows) add("--wait-for-browser")
                addAll(listOf("-no-remote", "-profile", profile.absolutePath, "--remote-debugging-port", "$port", url))
            }
        }
    }

private fun findExecutable(browser: SignInBrowser): String? {
    val candidates =
        when {
            OsUtil.isWindows -> {
                listOf("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")
                    .mapNotNull(System::getenv)
                    .flatMap { root -> browser.windowsPaths.map { File(root, it) } }
            }

            OsUtil.isMac -> {
                listOf("/Applications", "${System.getProperty("user.home")}/Applications")
                    .map { File(it, browser.macExecutable) }
            }

            else -> {
                System
                    .getenv("PATH")
                    .orEmpty()
                    .split(File.pathSeparatorChar)
                    .flatMap { directory -> browser.linuxCommands.map { File(directory, it) } }
            }
        }
    return candidates.firstOrNull { it.isFile && it.canExecute() }?.absolutePath
}

private fun defaultBrowserIdentifier(): String? =
    when {
        OsUtil.isWindows -> {
            commandOutput(
                "reg",
                "query",
                "HKCU\\Software\\Microsoft\\Windows\\Shell\\Associations\\UrlAssociations\\https\\UserChoice",
                "/v",
                "ProgId",
            )?.let { Regex("ProgId\\s+REG_SZ\\s+(\\S+)").find(it)?.groupValues?.get(1) }
        }

        OsUtil.isMac -> {
            commandOutput("defaults", "read", "com.apple.LaunchServices/com.apple.launchservices.secure", "LSHandlers")
                ?.let(::parseMacHttpsHandler)
        }

        else -> {
            commandOutput("xdg-settings", "get", "default-web-browser")?.trim()
        }
    }

/** Finds the bundle id registered for https in the output of `defaults read ... LSHandlers`. */
internal fun parseMacHttpsHandler(handlers: String): String? =
    handlers
        .split(Regex("\\n\\s*\\},?"))
        .firstOrNull { Regex("LSHandlerURLScheme\\s*=\\s*\"?https\"?;").containsMatchIn(it) }
        ?.let { Regex("LSHandlerRoleAll\\s*=\\s*\"?([A-Za-z][A-Za-z0-9.-]*)\"?;").find(it)?.groupValues?.get(1) }

private fun commandOutput(vararg command: String): String? {
    val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    return try {
        if (!process.waitFor(3, TimeUnit.SECONDS)) {
            null
        } else {
            process.inputStream
                .bufferedReader()
                .readText()
                .takeIf { process.exitValue() == 0 }
        }
    } finally {
        process.destroy()
    }
}
