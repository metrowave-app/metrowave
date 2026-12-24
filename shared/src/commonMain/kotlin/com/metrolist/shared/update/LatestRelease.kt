package com.metrolist.shared.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Lists every release, because GitHub leaves prereleases out of `releases/latest` and MetroWave's betas are prereleases. */
const val RELEASES_URL = "https://api.github.com/repos/metrowave-app/metrowave/releases?per_page=20"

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

/** Prerelease builds follow prereleases. Stable builds are only offered stable versions. */
fun offersRelease(
    tagName: String,
    prerelease: Boolean,
    installedVersion: String,
): Boolean {
    val release = ReleaseVersion.parse(tagName) ?: return false
    val installed = ReleaseVersion.parse(installedVersion) ?: return false
    return installed.prerelease.isNotEmpty() || (!prerelease && release.prerelease.isEmpty())
}

/** Returns the newest release in [responseJson] that is newer than [currentVersion] and offered to it. */
fun newerLatestRelease(
    responseJson: String,
    currentVersion: String,
): LatestRelease? {
    val current = ReleaseVersion.parse(currentVersion) ?: return null
    return json
        .decodeFromString<List<LatestRelease>>(responseJson)
        .filter { !it.draft && offersRelease(it.tagName, it.prerelease, currentVersion) }
        .mapNotNull { release -> ReleaseVersion.parse(release.tagName)?.let { release to it } }
        .filter { (_, version) -> version > current }
        .maxByOrNull { (_, version) -> version }
        ?.first
}
