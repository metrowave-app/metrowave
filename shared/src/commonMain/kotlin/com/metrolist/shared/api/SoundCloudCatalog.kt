package com.metrolist.shared.api

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.HomePageData
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.youtube.playback.PlaybackResource

data class TrackComment(
    val id: String,
    val author: String,
    val avatar: String?,
    val body: String,
    val position: Long?,
    val date: Long?,
)

data class CommentsPage(
    val items: List<TrackComment>,
    val next: String?,
)

expect object SoundCloudCatalog {
    suspend fun comments(
        id: String,
        next: String?,
    ): CommentsPage

    fun setLocale(
        language: String,
        country: String,
    )

    suspend fun home(continuation: String? = null): HomePageData

    suspend fun search(
        query: String,
        filter: SearchFilter? = null,
        continuation: String? = null,
    ): SearchResultPage

    suspend fun suggestions(query: String): List<String>

    suspend fun artist(id: String): ArtistPageResult

    suspend fun artistThumbnail(id: String): String?

    suspend fun expandShortLink(url: String): String?

    suspend fun artistTrackPage(
        id: String,
        continuation: String? = null,
    ): SoundCloudArtistTrackPage

    suspend fun artistTracks(id: String): List<SongItem>

    suspend fun playlist(
        id: String,
        continuation: String? = null,
    ): SoundCloudPlaylistPage

    suspend fun track(id: String): SongItem?

    /** Whether SoundCloud offers only a preview, or nothing, of this track in the current region. */
    suspend fun isRestricted(id: String): Boolean

    suspend fun trackDetails(id: String): SongWatchInformation?

    suspend fun relatedTracks(id: String): List<SongItem>

    suspend fun stream(
        id: String,
        quality: AudioQuality,
        allowHls: Boolean,
        refresh: Boolean = false,
        excludedProfiles: Set<String> = emptySet(),
    ): PlaybackResource
}

data class SoundCloudArtistTrackPage(
    val songs: List<SongItem>,
    val next: String?,
) {
    fun continuationFor(id: String): String? = next?.let { "$id|$it" }
}

data class SoundCloudPlaylistPage(
    val playlist: PlaylistItem?,
    val songs: List<SongItem>,
    val continuation: String?,
)

internal expect fun createSoundCloudCatalog(): SoundCloudCatalog?
