package com.metrolist.shared.state

import com.metrolist.shared.db.entities.isEpisodeComplete
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.settings.Settings

/** Tracks at least this long, such as DJ mixes and sets, keep their position like episodes do. */
internal const val LONG_TRACK_MS = 20 * 60 * 1000L

/** Whether playback of this song continues where it was left. */
fun SongItem.keepsPlaybackPosition(durationMs: Long = duration?.times(1000L) ?: 0L): Boolean =
    isPodcast || (durationMs >= LONG_TRACK_MS && Settings.shared.resumeLongTracks)

fun podcastResumePosition(
    song: SongItem,
    savedPositionMs: Long?,
    durationMs: Long = song.duration?.times(1000L) ?: 0L,
    requestedPositionMs: Long? = null,
): Long {
    requestedPositionMs?.let { return it.coerceAtLeast(0L) }
    if (!song.keepsPlaybackPosition(durationMs)) return 0L
    val position =
        savedPositionMs?.takeIf { it >= 0L }
            ?: song.playbackPositionMs?.takeIf { it > 0L }
            ?: song.playbackProgressPercent?.takeIf { it in 0..100 && durationMs > 0L }?.let { durationMs * it / 100L }
            ?: 0L
    return if (isEpisodeComplete(position, durationMs)) 0L else position
}
