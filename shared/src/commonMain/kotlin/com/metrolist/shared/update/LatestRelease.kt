package com.metrolist.shared.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The repository's releases. `releases/latest` would hide betas, which are the only releases until a stable one ships. */
const val RELEASES_URL = "https://api.github.com/repos/metrowave-app/metrowave/releases?per_page=50"

@Serializable
data class LatestRelease(
    @SerialName("tag_name") val tagName: String,
    @SerialName("html_url") val htmlUrl: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
) {
    val version: String get() = tagName.removePrefix("v")
}

private val json = Json { ignoreUnknownKeys = true }

/** Returns the newest release after [currentVersion]. Only beta builds are offered betas. */
fun newerRelease(
    responseJson: String,
    currentVersion: String,
): LatestRelease? {
    val current = ReleaseVersion.parse(currentVersion) ?: return null
    return json
        .decodeFromString<List<LatestRelease>>(responseJson)
        .filterNot { it.draft }
        .mapNotNull { release -> ReleaseVersion.parse(release.version)?.let { it to release } }
        .filter { (version, release) ->
            val isBeta = release.prerelease || version.prerelease.isNotEmpty()
            version > current && (!isBeta || current.prerelease.isNotEmpty())
        }.maxByOrNull { it.first }
        ?.second
}
