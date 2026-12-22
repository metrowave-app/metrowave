package com.metrolist.shared.utils

import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.metrolist.shared.api.SoundCloudKind
import com.metrolist.shared.api.parseSoundCloudLink
import com.metrolist.shared.api.soundCloudTimestamp
import com.metrolist.shared.api.soundCloudUrl

object ShareUrls {
    private const val MUSIC_DOMAIN = "https://music.youtube.com"
    private val youtubeVideoId = Regex("[A-Za-z0-9_-]{11}")

    fun canTimestampSong(songId: String): Boolean =
        (youtubeVideoId.matches(songId) && !songId.startsWith("local_")) ||
            soundCloudUrl(songId, SoundCloudKind.TRACK)?.let { parseSoundCloudLink(it) is YouTubeUrlParser.ParsedUrl.Video } == true

    fun songAtPosition(
        songId: String,
        positionMs: Long,
        durationMs: Long,
    ): String? {
        if (positionMs < 0L || durationMs <= 0L || !canTimestampSong(songId)) return null
        return song(songId, startSeconds = positionMs.coerceAtMost(durationMs - 1L) / 1_000L)
    }

    fun song(
        videoId: String,
        startSeconds: Long? = null,
    ): String =
        soundCloudUrl(videoId)?.let { url ->
            startSeconds?.let { "$url#t=${soundCloudTimestamp(it)}" } ?: url
        } ?: ("$MUSIC_DOMAIN/watch?v=$videoId" + (startSeconds?.let { "&t=${it.coerceAtLeast(0)}s" } ?: ""))

    fun party(
        roomCode: String,
        usePartyParam: Boolean = true,
    ): String =
        if (usePartyParam) {
            "https://metrolist.cc/party?r=$roomCode"
        } else {
            "https://metrolist.cc/listen?code=$roomCode"
        }

    fun playlist(playlistId: String): String = soundCloudUrl(playlistId) ?: "$MUSIC_DOMAIN/playlist?list=${playlistId.removePrefix("VL")}"

    fun album(albumId: String): String = soundCloudUrl(albumId) ?: "$MUSIC_DOMAIN/browse/$albumId"

    fun artist(artistId: String): String = soundCloudUrl(artistId) ?: "$MUSIC_DOMAIN/channel/$artistId"

    fun podcast(podcastId: String): String = "$MUSIC_DOMAIN/browse/$podcastId"
}
