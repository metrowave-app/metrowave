package com.metrolist.shared.api

import com.metrolist.shared.model.SongItem
import meow.nyx.spotlib.TrackItem

internal expect val spotifyTrackSearch: (suspend (String, Int) -> List<TrackItem>)?

// Matching algorithm adapted from JustNotesa/Meld's SpotifyMapper (GPL-3.0).
internal object SpotifyRecordingMatcher {
    fun closest(
        track: TrackItem,
        songs: List<SongItem>,
    ): SongItem? =
        songs
            .filterNot { it.isUnavailable }
            .map { song ->
                song to
                    matchScore(
                        track.name,
                        track.artists.firstOrNull().orEmpty(),
                        track.durationMs?.toInt() ?: 0,
                        song.title,
                        song.artists
                            .firstOrNull()
                            ?.name
                            .orEmpty(),
                        song.duration?.toInt(),
                    )
            }.maxByOrNull { it.second }
            ?.takeIf { it.second >= 0.65 }
            ?.first

    private val FEAT_PATTERN = Regex("\\(feat\\..*?\\)")
    private val FT_PATTERN = Regex("\\(ft\\..*?\\)")
    private val BRACKET_PATTERN = Regex("\\[.*?]")
    private val REMASTER_PATTERN = Regex("\\(.*?remaster.*?\\)", RegexOption.IGNORE_CASE)
    private val REMIX_PATTERN = Regex("\\(.*?remix.*?\\)", RegexOption.IGNORE_CASE)
    private val NON_ALNUM_PATTERN = Regex("[^\\p{L}\\p{N}\\s]")
    private val MULTI_SPACE_PATTERN = Regex("\\s+")

    fun matchScore(
        spotifyTitle: String,
        spotifyArtist: String,
        spotifyDurationMs: Int,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSec: Int?,
    ): Double {
        val titleScore =
            stringSimilarity(
                normalizeTitle(spotifyTitle),
                normalizeTitle(candidateTitle),
            )
        val artistScore =
            stringSimilarity(
                normalizeTitle(spotifyArtist),
                normalizeTitle(candidateArtist),
            )

        // Duration matching: tolerate up to 5 seconds difference
        val durationScore =
            if (candidateDurationSec != null && spotifyDurationMs > 0) {
                val spotifyDurationSec = spotifyDurationMs / 1000
                val diff = kotlin.math.abs(spotifyDurationSec - candidateDurationSec)
                when {
                    diff <= 2 -> 1.0
                    diff <= 5 -> 0.8
                    diff <= 10 -> 0.5
                    diff <= 30 -> 0.2
                    else -> 0.0
                }
            } else {
                0.5 // Neutral if duration unknown
            }

        // Weighted score: title most important, then artist, then duration
        return titleScore * 0.45 + artistScore * 0.35 + durationScore * 0.20
    }

    /**
     * Normalizes a title for comparison by lowering case and removing common suffixes.
     */
    private fun normalizeTitle(title: String): String =
        title
            .lowercase()
            .replace(FEAT_PATTERN, "")
            .replace(FT_PATTERN, "")
            .replace(BRACKET_PATTERN, "")
            .replace(REMASTER_PATTERN, "")
            .replace(REMIX_PATTERN, "")
            .replace(NON_ALNUM_PATTERN, "")
            .replace(MULTI_SPACE_PATTERN, " ")
            .trim()

    /**
     * Simple string similarity based on common character bigrams (Dice coefficient).
     */
    private fun stringSimilarity(
        a: String,
        b: String,
    ): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return 0.0

        val bigramsA = a.windowed(2).toSet()
        val bigramsB = b.windowed(2).toSet()
        val intersection = bigramsA.intersect(bigramsB).size

        return (2.0 * intersection) / (bigramsA.size + bigramsB.size)
    }
}
