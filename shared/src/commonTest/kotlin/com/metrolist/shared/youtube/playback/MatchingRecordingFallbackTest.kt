package com.metrolist.shared.youtube.playback

import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.shared.api.SoundCloudDownloadException
import com.metrolist.shared.api.SoundCloudDownloadFailure
import com.metrolist.shared.api.SpotifyRecordingMatcher
import com.metrolist.shared.api.recordingQueries
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class MatchingRecordingFallbackTest {
    private val blocked = StreamResolveException(StreamResolveException.Reason.UNAVAILABLE, "blocked")

    private fun song(
        title: String,
        artist: String,
        duration: Long?,
    ) = SongItem("id", title, null, listOf(ArtistTiny(null, artist)), null, duration)

    private suspend fun resolve(
        failure: Exception?,
        restricted: Boolean = true,
        match: SongItem? = song("Song", "Artist", 200),
        resolveMatch: suspend (SongItem) -> String = { "match" },
    ) = withMatchingRecording({ failure?.let { throw it } ?: "original" }, { restricted }, { match }, resolveMatch)

    @Test
    fun restrictedTracksUseTheMatchForPlaybackAndDownloads() =
        runTest {
            assertEquals("original", resolve(null))
            assertEquals("match", resolve(blocked))
            assertEquals("match", resolve(SoundCloudDownloadException(SoundCloudDownloadFailure.SIGN_IN)))
        }

    @Test
    fun otherFailuresAreKept() =
        runTest {
            val network = StreamResolveException(StreamResolveException.Reason.NETWORK, "offline")
            val disabled = SoundCloudDownloadException(SoundCloudDownloadFailure.UNAVAILABLE)
            assertSame(network, assertFailsWith<StreamResolveException> { resolve(network) })
            assertSame(disabled, assertFailsWith<SoundCloudDownloadException> { resolve(disabled, restricted = false) })
            assertSame(blocked, assertFailsWith<StreamResolveException> { resolve(blocked, match = null) })
            assertSame(blocked, assertFailsWith<StreamResolveException> { resolve(blocked) { error("no stream") } })
        }

    @Test
    fun matchesArtistFromTitleAndRejectsOtherLengths() {
        val candidate = song("Song", "Artist", 201)

        fun match(source: SongItem) =
            recordingQueries(source).firstNotNullOfOrNull { SpotifyRecordingMatcher.closest(it, listOf(candidate)) }
        assertEquals(candidate, match(song("Song", "Artist", 200)))
        assertEquals(candidate, match(song("Artist - Song", "Some Label", 200)))
        assertNull(match(song("Song", "Artist", 30)))
        assertNull(match(song("Song", "Somebody Else", 200)))
    }
}
