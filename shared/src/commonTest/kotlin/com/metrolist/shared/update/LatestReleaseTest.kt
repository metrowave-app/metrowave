package com.metrolist.shared.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LatestReleaseTest {
    private fun release(
        tag: String,
        prerelease: Boolean = false,
        draft: Boolean = false,
    ) = """{"tag_name":"$tag","html_url":"https://example.invalid/$tag","draft":$draft,"prerelease":$prerelease,"assets":[]}"""

    private fun response(vararg releases: String) = releases.joinToString(",", "[", "]")

    @Test
    fun reportsOnlyANewerParseableRelease() {
        assertEquals("14.0.1", newerLatestRelease(response(release("v14.0.1")), "14.0.0")?.version)
        assertEquals("14.0.0", newerLatestRelease(response(release("v14.0.0")), "14.0.0-rc8")?.version)
        assertNull(newerLatestRelease(response(release("v14.0.0")), "14.0.0"))
        assertNull(newerLatestRelease(response(release("v13.7.0")), "14.0.0"))
        assertNull(newerLatestRelease(response(release("nightly")), "14.0.0"))
    }

    @Test
    fun betaBuildsFollowNewerBetas() {
        val releases =
            response(
                release("nightly", prerelease = true),
                release("v0.3.2-beta", prerelease = true),
                release("v0.4.0-beta", prerelease = true),
                release("v0.5.0-beta", prerelease = true, draft = true),
            )

        assertEquals("0.4.0-beta", newerLatestRelease(releases, "0.3.2-beta")?.version)
        assertNull(newerLatestRelease(releases, "0.4.0-beta"))
    }

    @Test
    fun stableBuildsIgnorePrereleases() {
        val releases = response(release("v0.4.0-beta", prerelease = true), release("v0.4.0", prerelease = true), release("v0.3.1"))

        assertEquals("0.3.1", newerLatestRelease(releases, "0.3.0")?.version)
        assertNull(newerLatestRelease(releases, "0.3.1"))
    }
}
