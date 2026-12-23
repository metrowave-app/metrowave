package com.metrolist.shared.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LatestReleaseTest {
    private fun release(
        tag: String,
        prerelease: Boolean = false,
        draft: Boolean = false,
    ) = """{"tag_name":"$tag","html_url":"https://example.com/$tag","prerelease":$prerelease,"draft":$draft,"assets":[]}"""

    private fun newest(
        currentVersion: String,
        vararg releases: String,
    ) = newerRelease(releases.joinToString(",", "[", "]"), currentVersion)?.version

    @Test
    fun reportsOnlyANewerParseableRelease() {
        assertEquals("14.0.1", newest("14.0.0", release("v14.0.0"), release("v14.0.1")))
        assertEquals("14.0.0", newest("14.0.0-rc8", release("v14.0.0")))
        assertNull(newest("14.0.0", release("v14.0.0"), release("v13.7.0"), release("nightly", prerelease = true)))
        assertNull(newest("14.0.0"))
    }

    @Test
    fun onlyBetaBuildsAreOfferedBetas() {
        val beta = release("v0.3.1-beta", prerelease = true)

        assertEquals("0.3.1-beta", newest("0.3.0-beta", beta))
        assertEquals("0.3.1", newest("0.3.0-beta", beta, release("v0.3.1")))
        assertNull(newest("0.3.0", beta))
        assertNull(newest("0.3.0-beta", release("v0.3.1-beta", prerelease = true, draft = true)))
    }
}
