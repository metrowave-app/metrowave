package com.metrolist.shared.spotifyimport

import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import meow.nyx.spotlib.LogLevel
import meow.nyx.spotlib.SpotifyAuthException
import meow.nyx.spotlib.SpotifyClient
import meow.nyx.spotlib.SpotifyConfig
import meow.nyx.spotlib.SpotifySessionExpiredException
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
            try {
                spotifyAccount.searchTracks(query, offset)
            } catch (error: SpotifyAuthException) {
                if (error !is SpotifySessionExpiredException && Settings.shared.spotifySession.isNotBlank()) throw error
                anonymousSpotifyClient.searchTracks(query, offset)
            }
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
    val trackShelf =
        requireNotNull((search?.get("tracksV2") ?: search?.get("tracks")) as? JsonObject) {
            "Spotify search returned no track shelf"
        }
    val tracks = requireNotNull(trackShelf["items"] as? JsonArray) { "Spotify search returned no track items" }
    val results =
        tracks.mapIndexedNotNull { index, row ->
            val entry = row as? JsonObject ?: return@mapIndexedNotNull null
            val item = (entry["item"] as? JsonObject) ?: entry
            parseTrackItem(item, offset + index + 1).takeIf {
                it.type.equals("Track", ignoreCase = true) && !it.isLocal && it.name.isNotBlank() && it.artists.isNotEmpty()
            }
        }
    val total = (trackShelf["totalCount"] as? JsonPrimitive)?.intOrNull
    val next =
        (offset + tracks.size).takeIf {
            tracks.isNotEmpty() && if (total != null) it < total else tracks.size >= SPOTIFY_SEARCH_PAGE_SIZE
        }
    return SpotifySearchPage(results, next)
}
