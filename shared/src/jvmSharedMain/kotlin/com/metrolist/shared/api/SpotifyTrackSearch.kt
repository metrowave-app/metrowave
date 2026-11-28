package com.metrolist.shared.api

import com.metrolist.shared.network.sharedHttpEngine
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

private val client by lazy {
    SpotifyClient.create(SpotifyConfig(engine = sharedHttpEngine, allowAnonymous = true, logLevel = LogLevel.NONE))
}
private val searchLock = Mutex()

// Meld's searchDesktop operation, using the same anonymous client as MetroWave's Canvas lookup.
internal actual val spotifyTrackSearch: (suspend (String, Int) -> List<TrackItem>)? = { query, offset ->
    val data =
        searchLock.withLock {
            client.canvasQuery(
                operation = "searchDesktop",
                hash = "4801118d4a100f756e833d33984436a3899cff359c532f8fd3aaf174b60b3b49",
                variables =
                    buildJsonObject {
                        put("searchTerm", query)
                        put("offset", offset)
                        put("limit", 6)
                        put("numberOfTopResults", 5)
                        put("includeAudiobooks", false)
                        put("includeArtistHasConcertsField", false)
                        put("includePreReleases", false)
                        put("includeLocalConcertsField", false)
                        put("includeAuthors", false)
                    },
            )
        }
    val search = (data["data"] as? JsonObject)?.get("searchV2") as? JsonObject
    val tracks = (search?.get("tracksV2") as? JsonObject)?.get("items") as? JsonArray
    requireNotNull(tracks).mapIndexedNotNull { index, row ->
        val item = (row as? JsonObject)?.get("item") as? JsonObject ?: return@mapIndexedNotNull null
        parseTrackItem(item, offset + index).takeIf { it.type == "Track" && it.name.isNotBlank() && it.artists.isNotEmpty() }
    }
}
