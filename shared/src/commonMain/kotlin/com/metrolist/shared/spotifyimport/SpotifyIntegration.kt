package com.metrolist.shared.spotifyimport

import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import meow.nyx.spotlib.LogLevel
import meow.nyx.spotlib.SpotifyClient
import meow.nyx.spotlib.SpotifyConfig
import meow.nyx.spotlib.TrackItem
import meow.nyx.spotlib.parseTrackItem
import meow.nyx.spotlib.spotifyHttpEngine

val spotifyAccount: SpotifyImportManager by lazy {
    SpotifyImportManager(
        clientFactory = { SpotifyClient.create(SpotifyConfig(engine = spotifyHttpEngine, logLevel = LogLevel.NONE)) },
        loadStoredSession = { Settings.shared.spotifySession },
        saveStoredSession = { Settings.shared.spotifySession = it },
    )
}
private val anonymousSpotifyClient by lazy {
    SpotifyClient.create(SpotifyConfig(engine = spotifyHttpEngine, allowAnonymous = true, logLevel = LogLevel.NONE))
}
private val searchMutex = Mutex()

internal const val SPOTIFY_SEARCH_PAGE_SIZE = 12

internal suspend fun spotifyTrackSearch(
    query: String,
    offset: Int,
): SpotifySearchPage =
    searchMutex.withLock {
        if (Settings.shared.spotifySession.isBlank()) {
            anonymousSpotifyClient.searchTracks(query, offset)
        } else {
            spotifyAccount.searchTracks(query, offset)
        }
    }

internal data class SpotifySearchPage(
    val tracks: List<TrackItem>,
    val nextOffset: Int?,
)

internal suspend fun SpotifyClient.searchTracks(
    query: String,
    offset: Int,
): SpotifySearchPage {
    val data =
        canvasQuery(
            operation = "searchDesktop",
            hash = "4801118d4a100f756e833d33984436a3899cff359c532f8fd3aaf174b60b3b49",
            variables =
                buildJsonObject {
                    put("searchTerm", query)
                    put("offset", offset)
                    put("limit", SPOTIFY_SEARCH_PAGE_SIZE)
                    put("numberOfTopResults", 5)
                    put("includeAudiobooks", false)
                    put("includeArtistHasConcertsField", false)
                    put("includePreReleases", false)
                    put("includeLocalConcertsField", false)
                    put("includeAuthors", false)
                },
        )
    val search = (data["data"] as? JsonObject)?.get("searchV2") as? JsonObject
    val tracks = (search?.get("tracksV2") as? JsonObject)?.get("items") as? JsonArray
    val results =
        requireNotNull(tracks).mapIndexedNotNull { index, row ->
            val item = (row as? JsonObject)?.get("item") as? JsonObject ?: return@mapIndexedNotNull null
            parseTrackItem(item, offset + index).takeIf { it.type == "Track" && it.name.isNotBlank() && it.artists.isNotEmpty() }
        }
    val next = (offset + SPOTIFY_SEARCH_PAGE_SIZE).takeIf { tracks.size >= SPOTIFY_SEARCH_PAGE_SIZE }
    return SpotifySearchPage(results, next)
}
