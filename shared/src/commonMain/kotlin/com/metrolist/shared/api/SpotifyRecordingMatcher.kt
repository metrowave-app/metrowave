package com.metrolist.shared.api

import com.metrolist.shared.model.SongItem
import meow.nyx.spotlib.TrackItem
import kotlin.math.abs

// Matching algorithm adapted from JustNotesa/Meld's SpotifyMapper (GPL-3.0).
internal object SpotifyRecordingMatcher {
    fun closest(
        track: TrackItem,
        songs: List<SongItem>,
    ): SongItem? =
        songs
            .asSequence()
            .filterNot { it.isUnavailable }
            .mapNotNull { song ->
                val score =
                    track.artists.maxOfOrNull { artist ->
                        song.artists.maxOfOrNull { candidateArtist ->
                            matchScore(track.name, artist, track.durationMs, song.title, candidateArtist.name, song.duration)
                        } ?: 0.0
                    } ?: 0.0
                if (score > 0.0) song to score else null
            }.maxByOrNull { it.second }
            ?.first

    private val FEATURE_PATTERN =
        Regex("""\s*[(\[](?:feat\.?|ft\.?|featuring)\s[^)\]]*[)\]]|\s+(?:feat\.?|ft\.?|featuring)\s.*$""", RegexOption.IGNORE_CASE)
    private val REMASTER_PATTERN = Regex("""\((?:\d{4} )?remaster(?:ed)?(?: \d{4})?\)""", RegexOption.IGNORE_CASE)
    private val VARIANT_PATTERN = Regex("""\b(?:live|remix|acoustic|instrumental|karaoke|demo|sped up|slowed)\b""")
    private val NON_ALNUM_PATTERN = Regex("[^\\p{L}\\p{N}\\p{M}\\s]")
    private val MULTI_SPACE_PATTERN = Regex("\\s+")

    private fun matchScore(
        spotifyTitle: String,
        spotifyArtist: String,
        spotifyDurationMs: Long?,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSec: Long?,
    ): Double {
        val sourceTitle = normalizeTitle(spotifyTitle)
        val targetTitle = normalizeTitle(candidateTitle)
        val titleScore = stringSimilarity(sourceTitle, targetTitle)
        val artistScore = stringSimilarity(normalizeTitle(spotifyArtist), normalizeTitle(candidateArtist))
        if (titleScore < 0.85 || artistScore < 0.85) return 0.0
        if (sourceTitle != targetTitle &&
            (VARIANT_PATTERN.containsMatchIn(sourceTitle) || VARIANT_PATTERN.containsMatchIn(targetTitle))
        ) {
            return 0.0
        }

        val durationDifference =
            if (spotifyDurationMs != null && spotifyDurationMs > 0 && candidateDurationSec != null && candidateDurationSec > 0) {
                abs(spotifyDurationMs / 1000 - candidateDurationSec)
            } else {
                null
            }
        if (durationDifference != null && durationDifference > 10) return 0.0
        val durationScore =
            when (durationDifference) {
                null -> 0.5
                in 0L..2L -> 1.0
                in 3L..5L -> 0.8
                else -> 0.5
            }
        return titleScore * 0.45 + artistScore * 0.35 + durationScore * 0.20
    }

    /**
     * Normalizes a title for comparison by lowering case and removing common suffixes.
     */
    private fun normalizeTitle(title: String): String =
        title
            .lowercase()
            .replace(FEATURE_PATTERN, "")
            .replace(REMASTER_PATTERN, "")
            .replace(NON_ALNUM_PATTERN, " ")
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

/** SoundCloud often names the label as uploader and puts the artist in the title, so both readings are tried. */
internal fun recordingQueries(song: SongItem): List<TrackItem> {
    fun query(
        title: String,
        artists: List<String>,
    ) = TrackItem(uri = "", name = title, artists = artists, durationMs = song.duration?.times(1000L))

    val parts = song.title.split(" - ", limit = 2).map(String::trim)
    val artists = song.artists.map { it.name }.filter(String::isNotBlank)
    return buildList {
        if (parts.size == 2 && parts.all(String::isNotBlank)) add(query(parts[1], listOf(parts[0])))
        if (artists.isNotEmpty()) add(query(song.title, artists))
    }
}
