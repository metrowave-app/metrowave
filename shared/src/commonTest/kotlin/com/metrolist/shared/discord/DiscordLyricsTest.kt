package com.metrolist.shared.discord

import com.metrolist.shared.model.LyricsEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DiscordLyricsTest {
    @Test
    fun handlesOffsetsGapsAndBackwardSeeks() {
        val lyrics =
            DiscordLyrics(
                listOf(
                    LyricsEntry(1_000, "first", endTime = 2_000),
                    LyricsEntry(1_200, "backing", isBackground = true),
                    LyricsEntry(3_000, "second"),
                ),
                100,
            )
        assertNull(lyrics.lineAt(799, 100))
        assertEquals("first", lyrics.lineAt(800, 100))
        assertNull(lyrics.lineAt(1_800, 100))
        assertEquals("second", lyrics.lineAt(3_000, -100))
        assertNull(lyrics.lineAt(8_000, -100))
        assertEquals("first", lyrics.lineAt(1_500, 0))
    }

    @Test
    fun skipsUntimedTextAndPreservesUnicode() {
        assertNull(DiscordLyrics(listOf(LyricsEntry(0, "plain")), 0).lineAt(500, 0))
        val text = "a".repeat(127)
        assertEquals(text, DiscordLyrics(listOf(LyricsEntry(1, text + "🎶")), 0).lineAt(1, 0))
    }
}
