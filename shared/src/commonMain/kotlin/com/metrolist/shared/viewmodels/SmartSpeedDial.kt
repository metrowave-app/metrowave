package com.metrolist.shared.viewmodels

import com.metrolist.shared.db.daos.SongPlay
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.canonicalHomeItemId
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.pow
import kotlin.time.Instant

private const val DAY_MS = 86_400_000.0
private const val HABIT_HALF_LIFE_DAYS = 14.0
private const val SKIPPED_PLAY_MS = 15_000L
private const val SHORT_PLAY_MS = 30_000L
private const val FULL_PLAY_MS = 180_000.0
private const val SAME_TIME_OF_DAY_HOURS = 2
private const val SAME_TIME_OF_DAY_BONUS = 1.5
private const val LIKED_BONUS = 1.25
private const val MAX_SONGS_PER_ARTIST = 3
private const val MIN_SONGS_PER_COLLECTION = 2
private const val MAX_ARTISTS = 5
private const val MAX_ALBUMS = 3

internal data class ListeningHabit(
    val songId: String,
    val score: Double,
)

/** Songs the listener returns to, strongest first. Recent plays count more, and so do plays from around this time of day. */
internal fun rankListeningHabits(
    plays: List<SongPlay>,
    likedIds: Set<String>,
    now: Long,
    timeZone: TimeZone,
): List<ListeningHabit> {
    fun hour(timestamp: Long) = Instant.fromEpochMilliseconds(timestamp).toLocalDateTime(timeZone).hour

    val currentHour = hour(now)
    return plays
        .groupBy(SongPlay::songId)
        .map { (songId, songPlays) ->
            val score =
                songPlays.sumOf { play ->
                    val ageDays = (now - play.playedAt).coerceAtLeast(0) / DAY_MS
                    val hoursApart = abs(hour(play.playedAt) - currentHour).let { minOf(it, 24 - it) }
                    // Plays synced from an account carry no reliable time of day.
                    val timeOfDay = if (play.playTimeKnown && hoursApart <= SAME_TIME_OF_DAY_HOURS) SAME_TIME_OF_DAY_BONUS else 1.0
                    play.weight() * timeOfDay * 0.5.pow(ageDays / HABIT_HALF_LIFE_DAYS)
                }
            ListeningHabit(songId, if (songId in likedIds) score * LIKED_BONUS else score)
        }.filter { it.score > 0 }
        .sortedWith(compareByDescending(ListeningHabit::score).thenBy(ListeningHabit::songId))
}

private fun SongPlay.weight(): Double =
    when {
        !playTimeKnown -> 0.6
        playTime < SKIPPED_PLAY_MS -> -0.3
        playTime < SHORT_PLAY_MS -> 0.2
        else -> (playTime / FULL_PLAY_MS).coerceIn(0.5, 1.0)
    }

/** Artists and albums behind several of the listener's habits, strongest first. */
internal fun habitCollections(habits: List<Pair<SongItem, Double>>): List<YTItem> {
    val artists =
        habits
            .mapNotNull { (song, score) ->
                val artist = song.artists.firstOrNull()?.takeIf { !it.id.isNullOrBlank() } ?: return@mapNotNull null
                ArtistItem(artist.id.orEmpty(), artist.name, artist.thumbnail ?: song.thumbnail) to score
            }.strongest(MAX_ARTISTS)
    val albums =
        habits
            .mapNotNull { (song, score) ->
                val album = song.album?.takeIf { !it.id.isNullOrBlank() && it.name.isNotBlank() } ?: return@mapNotNull null
                AlbumItem(album.id.orEmpty(), album.name, song.thumbnail, song.artists) to score
            }.strongest(MAX_ALBUMS)
    return interleave(listOf(artists, albums))
}

private fun <T : YTItem> List<Pair<T, Double>>.strongest(limit: Int): List<T> =
    groupBy { it.first.id }
        .values
        .filter { it.size >= MIN_SONGS_PER_COLLECTION }
        .sortedByDescending { entries -> entries.sumOf { it.second } }
        .take(limit)
        .map { it.first().first }

private enum class SpeedDialSlot { HABIT, COLLECTION, FRESH }

private val speedDialPattern =
    listOf(
        SpeedDialSlot.HABIT,
        SpeedDialSlot.HABIT,
        SpeedDialSlot.COLLECTION,
        SpeedDialSlot.HABIT,
        SpeedDialSlot.FRESH,
        SpeedDialSlot.HABIT,
        SpeedDialSlot.COLLECTION,
        SpeedDialSlot.HABIT,
        SpeedDialSlot.FRESH,
    )

/**
 * Mixes what the listener plays, the artists, albums and playlists around it, and music they have not played yet.
 * An exhausted group gives its tiles to the next one, so a new listener gets suggestions instead of an empty grid.
 */
internal fun smartSpeedDialRecommendations(
    habits: List<SongItem>,
    collections: List<YTItem>,
    fresh: List<List<YTItem>>,
): List<YTItem> {
    val habitIds = habits.mapTo(mutableSetOf(), ::canonicalHomeItemId)
    val queues =
        mapOf(
            SpeedDialSlot.HABIT to ArrayDeque<YTItem>(habits),
            SpeedDialSlot.COLLECTION to ArrayDeque(collections.filterNot { it is PlaylistItem && it.isEditable }),
            SpeedDialSlot.FRESH to
                ArrayDeque(
                    interleave(fresh).filterNot { (it is PlaylistItem && it.isEditable) || canonicalHomeItemId(it) in habitIds },
                ),
        )
    val seen = mutableSetOf<String>()
    val songsByArtist = mutableMapOf<String, Int>()
    val overflow = mutableListOf<YTItem>()

    fun next(slot: SpeedDialSlot): YTItem? {
        val queue = queues.getValue(slot)
        while (true) {
            val item = queue.removeFirstOrNull() ?: return null
            if (!seen.add(canonicalHomeItemId(item))) continue
            val artist = (item as? SongItem)?.artists?.firstOrNull()?.let { it.id ?: it.name } ?: return item
            val count = songsByArtist[artist] ?: 0
            if (count >= MAX_SONGS_PER_ARTIST) {
                overflow += item
                continue
            }
            songsByArtist[artist] = count + 1
            return item
        }
    }

    return buildList {
        var position = 0
        while (true) {
            val slot = speedDialPattern[position++ % speedDialPattern.size]
            add(next(slot) ?: SpeedDialSlot.entries.firstNotNullOfOrNull(::next) ?: break)
        }
        addAll(overflow)
    }
}

internal fun <T> interleave(lists: List<List<T>>): List<T> =
    buildList {
        repeat(lists.maxOfOrNull { it.size } ?: 0) { index ->
            lists.forEach { list -> if (index < list.size) add(list[index]) }
        }
    }
