package com.metrolist.shared.discord

import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.model.LyricsEntry

class DiscordLyrics(
    entries: List<LyricsEntry>,
    private val offsetMs: Int,
) {
    private val lines = entries.filterNot { it.isBackground }.sortedBy { it.time }.takeIf(LyricsUtils::hasPlaybackTiming).orEmpty()

    fun lineAt(
        positionMs: Long,
        globalOffsetMs: Int,
    ): String? {
        val offset = LyricsUtils.combinedLyricsOffsetMs(offsetMs, globalOffsetMs)
        val position = LyricsUtils.lyricsPositionForOffset(positionMs, offset)
        val found = lines.binarySearchBy(position) { it.time }
        val index = if (found >= 0) found else -found - 2
        val line = lines.getOrNull(index) ?: return null
        if (position >= LyricsUtils.getLineEndTime(line, lines.getOrNull(index + 1), 5_000L)) return null
        return line.text.trim().replace('\n', ' ').take(128).trimEnd { it.isHighSurrogate() }.ifBlank { null }
    }
}
