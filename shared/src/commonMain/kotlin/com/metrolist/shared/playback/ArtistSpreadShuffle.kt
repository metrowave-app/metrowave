package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem
import kotlin.random.Random

/**
 * Shuffles so that one artist does not play twice in a row while another is still waiting.
 * [previous] is the artist heard just before the first result.
 */
internal fun <T> List<T>.shuffledSpreadingArtists(
    previous: String? = null,
    random: Random = Random,
    artistOf: (T) -> String?,
): List<T> {
    // Songs without an artist count as distinct artists.
    val queues = LinkedHashMap<Any, ArrayDeque<T>>()
    shuffled(random).forEach { item -> queues.getOrPut(artistOf(item) ?: Any()) { ArrayDeque() }.add(item) }
    val result = ArrayList<T>(size)
    var last: Any? = previous
    while (result.size < size) {
        val remaining = size - result.size
        val others = queues.entries.filter { it.key != last }.ifEmpty { queues.entries.toList() }
        // An artist holding half of what is left has to play now or it will end up back to back.
        val artist =
            others.firstOrNull { it.value.size * 2 > remaining }
                ?: run {
                    var ticket = random.nextInt(others.sumOf { it.value.size })
                    others.first {
                        ticket -= it.value.size
                        ticket < 0
                    }
                }
        val key = artist.key
        result += artist.value.removeFirst()
        if (artist.value.isEmpty()) queues.remove(key)
        last = key
    }
    return result
}

internal val SongItem.shuffleArtist: String?
    get() = artists.firstOrNull()?.let { it.id ?: it.name }

/** A random order for [this] that keeps the same artist apart. */
fun List<SongItem>.shuffledSongs(): List<SongItem> = shuffledSpreadingArtists { it.shuffleArtist }
