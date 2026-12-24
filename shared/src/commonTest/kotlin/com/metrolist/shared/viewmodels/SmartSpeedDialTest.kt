package com.metrolist.shared.viewmodels

import com.metrolist.shared.db.daos.SongPlay
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.MusicSearchSource
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.includes
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartSpeedDialTest {
    @Test
    fun recentPlaysOutrankOldOnes() {
        val ranked = rank(play("old", daysAgo = 60), play("old", daysAgo = 59), play("new", daysAgo = 1))

        assertEquals(listOf("new", "old"), ranked)
    }

    @Test
    fun playsFromThisTimeOfDayAndLikesRankHigher() {
        assertEquals(
            listOf("evening", "morning"),
            rank(play("morning", daysAgo = 1, hoursAgo = 12), play("evening", daysAgo = 2)),
        )
        assertEquals(listOf("b", "a"), rank(play("a", daysAgo = 1), play("b", daysAgo = 1), liked = setOf("b")))
    }

    @Test
    fun skippedSongsAreNotHabits() {
        assertEquals(
            listOf("played"),
            rank(play("skipped", daysAgo = 0, playTime = 5_000), play("played", daysAgo = 3)),
        )
    }

    @Test
    fun collectionsNeedSeveralHabitSongs() {
        val first = song("1", artist = "a", album = "x") to 3.0
        val second = song("2", artist = "a", album = "x") to 2.0
        val single = song("3", artist = "b", album = "y") to 9.0

        val collections = habitCollections(listOf(first, second, single))

        assertEquals(listOf("a", "x"), collections.map(YTItem::id))
        assertTrue(collections[0] is ArtistItem)
        assertTrue(collections[1] is AlbumItem)
    }

    @Test
    fun mixAlternatesHabitsCollectionsAndNewMusic() {
        val result =
            smartSpeedDialRecommendations(
                habits = List(5) { song("habit-$it") },
                collections = List(2) { ArtistItem("artist-$it", "Artist", null) },
                fresh = listOf(listOf(song("fresh-0"), song("habit-0")), listOf(song("fresh-1"))),
            )

        assertEquals(
            listOf("habit-0", "habit-1", "artist-0", "habit-2", "fresh-0", "habit-3", "artist-1", "habit-4", "fresh-1"),
            result.map(YTItem::id),
        )
    }

    @Test
    fun newListenerGetsSuggestionsInsteadOfAnEmptyGrid() {
        val fresh = List(12) { song("fresh-$it") }

        assertEquals(fresh, smartSpeedDialRecommendations(emptyList(), emptyList(), listOf(fresh)))
        assertTrue(smartSpeedDialRecommendations(emptyList(), emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun oneArtistDoesNotFillTheFirstTiles() {
        val habits = List(5) { song("same-$it", artist = "same") } + song("other")

        assertEquals(
            listOf("same-0", "same-1", "same-2", "other", "same-3", "same-4"),
            smartSpeedDialRecommendations(habits, emptyList(), emptyList()).map(YTItem::id),
        )
    }

    @Test
    fun ownEditablePlaylistsStayOutOfSuggestions() {
        val own = PlaylistItem("own", "Own", null, isEditable = true)
        val saved = PlaylistItem("saved", "Saved", null)

        assertEquals(listOf(saved), smartSpeedDialRecommendations(emptyList(), listOf(own, saved), listOf(listOf(own))))
    }

    @Test
    fun automaticIncludesEveryProvider() {
        MusicSearchSource.entries.forEach { assertTrue(MusicSearchSource.AUTO.includes(it)) }
        assertTrue(MusicSearchSource.SPOTIFY.includes(MusicSearchSource.SPOTIFY))
        assertFalse(MusicSearchSource.SOUNDCLOUD.includes(MusicSearchSource.YOUTUBE_MUSIC))
        assertTrue(belongsToCatalog(song("dQw4w9WgXcQ"), MusicSearchSource.AUTO, emptySet()))
        assertFalse(belongsToCatalog(song("dQw4w9WgXcQ"), MusicSearchSource.SOUNDCLOUD, emptySet()))
    }

    @Test
    fun shelvesWithTheSameTitleAreJoined() {
        val merged =
            mergeShelvesByTitle(
                listOf(
                    HomeSection("Playlists", listOf(song("a"), song("b"))),
                    HomeSection("Liked songs", listOf(song("c"))),
                    HomeSection("playlists ", listOf(song("d"), song("a"))),
                ),
            )

        assertEquals(listOf("Playlists", "Liked songs"), merged.map(HomeSection::title))
        assertEquals(listOf("a", "d", "b"), merged.first().items.map(YTItem::id))
    }

    private fun rank(
        vararg plays: SongPlay,
        liked: Set<String> = emptySet(),
    ) = rankListeningHabits(plays.toList(), liked, NOW, TimeZone.UTC).map(ListeningHabit::songId)

    private fun play(
        id: String,
        daysAgo: Int,
        hoursAgo: Int = 0,
        playTime: Long = 200_000,
    ) = SongPlay(id, NOW - daysAgo * DAY - hoursAgo * HOUR, playTime, playTimeKnown = true)

    private fun song(
        id: String,
        artist: String = id,
        album: String? = null,
    ) = SongItem(id, id, null, listOf(ArtistTiny(artist, artist)), album?.let { AlbumTiny(it, it) })

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR

        // 2026-01-01T20:00:00Z
        const val NOW = 1_767_297_600_000L
    }
}
