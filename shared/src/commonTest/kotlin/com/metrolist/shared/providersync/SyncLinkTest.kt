package com.metrolist.shared.providersync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncLinkTest {
    private val link = SyncLink(SyncProvider.SPOTIFY, "spotify:user:a", "spotify:playlist:1", "Mix")

    @Test
    fun linksSurviveEncoding() {
        val links = listOf(link, link.copy(provider = SyncProvider.SOUNDCLOUD, account = "7", remoteId = "likes", liked = true))

        assertEquals(links, SyncLinkCodec.decode(SyncLinkCodec.encode(links)))
        assertEquals(emptyList(), SyncLinkCodec.decode(""))
        assertEquals(emptyList(), SyncLinkCodec.decode("not json"))
    }

    @Test
    fun otherAccountsKeepTheirOwnLink() {
        val other = link.copy(account = "spotify:user:b")

        assertEquals(listOf(link.copy(trackCount = 3), other), listOf(link, other).updated(link.copy(trackCount = 3)))
    }

    @Test
    fun removedLinksStayRemoved() {
        assertEquals(emptyList(), emptyList<SyncLink>().updated(link))
    }

    @Test
    fun changesCountRepeatedSongs() {
        assertEquals(1 to 2, syncChanges(listOf("a", "a", "b"), listOf("a", "c")))
        assertEquals(0 to 0, syncChanges(listOf("a", "b"), listOf("b", "a")))
        assertEquals(2 to 0, syncChanges(emptyList(), listOf("a", "a")))
    }

    @Test
    fun linksAreDueAfterTheInterval() {
        val synced = link.copy(lastSyncedAt = 1_000)

        assertFalse(synced.isDue(1_000 + AUTO_SYNC_INTERVAL_MS - 1))
        assertTrue(synced.isDue(1_000 + AUTO_SYNC_INTERVAL_MS))
        // A clock that moved backwards must not freeze syncing.
        assertTrue(synced.isDue(0))
    }
}
