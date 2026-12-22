/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.player

internal data class QueueActionEntry(
    val key: Long,
    val trackId: String,
    val canRemove: Boolean,
)

internal data class QueueActionPlan(
    val all: Set<Long>,
    val upcoming: Set<Long>,
    val duplicates: Set<Long>,
)

internal fun planQueueActions(
    entries: List<QueueActionEntry>,
    currentKey: Long?,
): QueueActionPlan {
    val queued = entries.filter { it.key >= 0 }
    val currentIndex = queued.indexOfFirst { it.key == currentKey }
    val upcoming = if (currentIndex >= 0) queued.drop(currentIndex + 1) else emptyList()
    val seen = mutableSetOf<String>()
    queued.getOrNull(currentIndex)?.let { seen.add(it.trackId) }
    val duplicates =
        buildSet {
            for (entry in upcoming) {
                val first = seen.add(entry.trackId)
                if (!first && entry.canRemove) add(entry.key)
            }
        }
    return QueueActionPlan(
        all = queued.mapTo(linkedSetOf(), QueueActionEntry::key),
        upcoming = upcoming.mapTo(linkedSetOf(), QueueActionEntry::key),
        duplicates = duplicates,
    )
}

internal fun planRecommendationSave(
    tracks: List<QueueTrack>,
    currentKey: Long?,
): Set<Long> {
    val current = tracks.firstOrNull { it.entryKey >= 0L && it.entryKey == currentKey && it.queueIndex >= 0 } ?: return emptySet()
    return tracks
        .asSequence()
        .filter { it.entryKey >= 0L && it.queueIndex > current.queueIndex && it.isGenerated }
        .sortedBy(QueueTrack::queueIndex)
        .mapTo(linkedSetOf(), QueueTrack::entryKey)
}
