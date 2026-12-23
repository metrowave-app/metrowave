package com.metrolist.shared.api

import com.metrolist.shared.model.SongItem
import kotlin.math.abs

/**
 * The [candidates] that are not already among [present]. SoundCloud titles often read "Artist - Title" and the
 * uploader is not always the artist, so a matching length plus the title is enough.
 */
internal fun songsMissingFrom(
    candidates: List<SongItem>,
    present: List<SongItem>,
    limit: Int = 8,
): List<SongItem> {
    val known = present.map { it.title.searchKey() to it.duration }
    return candidates
        .filterNot { candidate ->
            val title = candidate.title.searchKey()
            val length = candidate.duration
            title.isNotEmpty() &&
                known.any { (other, otherLength) ->
                    title in other && length != null && otherLength != null && abs(length - otherLength) <= 5
                }
        }.take(limit)
}

private fun String.searchKey(): String = lowercase().filter(Char::isLetterOrDigit)
