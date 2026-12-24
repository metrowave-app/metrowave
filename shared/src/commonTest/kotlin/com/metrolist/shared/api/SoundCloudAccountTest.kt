package com.metrolist.shared.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoundCloudAccountTest {
    @Test
    fun onlyTheNamedSessionCookieIsAcceptedAndDecoded() {
        assertEquals(
            "sample-account-token.with-dots",
            soundCloudSessionCookie("other=sample-other-session; oauth_token=sample-account-token%2Ewith-dots"),
        )
        assertNull(soundCloudSessionCookie("pref_oauth_token=sample-account-token"))
        assertNull(soundCloudSessionCookie("oauth_token=sample-account-token%0D%0AInjected"))
    }

    @Test
    fun readSessionOnlyFromKnownHttpsOrigins() {
        assertTrue(soundCloudSignInOrigin("https://soundcloud.com/you/library"))
        assertTrue(soundCloudSignInOrigin("https://secure.soundcloud.com/signin"))
        assertFalse(soundCloudSignInOrigin("https://soundcloud.com.example.org/signin"))
        assertFalse(soundCloudSignInOrigin("https://example.org@soundcloud.com/signin"))
        assertFalse(soundCloudSignInOrigin("https://soundcloud.com:444/signin"))
        assertFalse(soundCloudSignInOrigin("http://soundcloud.com/signin"))
    }

    @Test
    fun onlyTracksWithArtistDownloadsEnabledCanUseTheOriginal() {
        fun track(json: String) = soundCloudDownloadTrackId(Json.parseToJsonElement(json).jsonObject)
        assertEquals("42", track("""{"kind":"track","id":42,"downloadable":true,"has_downloads_left":true}"""))
        assertNull(track("""{"kind":"track","id":42,"downloadable":false}"""))
        assertNull(track("""{"kind":"track","id":42,"downloadable":true,"has_downloads_left":false}"""))
        assertNull(track("""{"kind":"track","id":"42/download","downloadable":true}"""))
    }

    @Test
    fun acceptsTrackUrnsButRejectsMismatchedOrNonTrackIdentifiers() {
        fun track(json: String) = soundCloudDownloadTrackId(Json.parseToJsonElement(json).jsonObject)
        assertEquals("42", track("""{"kind":"track","id":"soundcloud:tracks:42","downloadable":true}"""))
        assertEquals("42", track("""{"kind":"track","urn":"soundcloud:tracks:42","downloadable":true}"""))
        assertEquals("42", track("""{"kind":"track","id":42,"urn":"soundcloud:tracks:42","downloadable":true}"""))
        assertNull(track("""{"kind":"track","id":43,"urn":"soundcloud:tracks:42","downloadable":true}"""))
        assertNull(track("""{"kind":"track","urn":"soundcloud:playlists:42","downloadable":true}"""))
        assertNull(track("""{"kind":"track","urn":"soundcloud:tracks:42"}"""))
        assertNull(track("""{"kind":"track","urn":"soundcloud:tracks:42","downloadable":false}"""))
    }

    @Test
    fun readsProfileIdsFromNumbersAndUrns() {
        fun user(json: String) = soundCloudUserId(Json.parseToJsonElement(json).jsonObject)
        assertEquals("42", user("""{"id":42}"""))
        assertEquals("42", user("""{"urn":"soundcloud:users:42"}"""))
        assertNull(user("""{"urn":"soundcloud:tracks:42"}"""))
        assertNull(user("""{"id":"42/followings"}"""))
    }

    @Test
    fun originalDownloadRequiresAnHttpsSoundCloudCdnUrl() {
        assertTrue(soundCloudDownloadUrl("https://cf-media.sndcdn.com/song?signature=sample") != null)
        assertNull(soundCloudDownloadUrl("https://cf-media.sndcdn.com.example.com/song"))
        assertNull(soundCloudDownloadUrl("https://someone@cf-media.sndcdn.com/song"))
        assertNull(soundCloudDownloadUrl("http://cf-media.sndcdn.com/song"))
    }

    @Test
    fun libraryShowsTheFullLengthOfPreviewOnlyTracks() {
        val song =
            Json
                .parseToJsonElement(
                    """{"permalink_url":"https://soundcloud.com/artist/song","title":"Song","policy":"SNIP","duration":30000,"full_duration":215000}""",
                ).jsonObject
                .toLibrarySong()
        assertEquals(215L, song?.duration)
    }
}
