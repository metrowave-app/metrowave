package com.metrolist.shared.spotifyimport

import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import kotlin.test.Test
import kotlin.test.assertEquals

class SpotifyAccountPlaylistsTest {
    @Test
    fun addsMissingLikesAndPreservesExistingMetadata() {
        val playlist = PlaylistMeta("spotify:playlist:test", "Test")
        val likes = PlaylistMeta("spotify:collection:tracks", "Likes", source = PlaylistSource.LIKED_SONGS)
        assertEquals(listOf(likes, playlist), SpotifyImportManager.accountPlaylists(listOf(playlist, playlist), "Likes"))
        val actual = likes.copy(trackCount = 99)
        assertEquals(listOf(actual), SpotifyImportManager.accountPlaylists(listOf(actual), "Other"))
    }
}
