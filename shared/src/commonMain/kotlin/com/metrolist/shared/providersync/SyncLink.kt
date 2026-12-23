package com.metrolist.shared.providersync

import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.metrolist.shared.api.parseSoundCloudLink
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
enum class SyncProvider { SPOTIFY, SOUNDCLOUD, YOUTUBE_MUSIC }

/** The account of a link that was pasted rather than taken from a signed-in library. */
internal const val PASTED_LINK_ACCOUNT = "link"

internal data class PublicPlaylistLink(
    val provider: SyncProvider,
    val remoteId: String,
)

private val spotifyCollectionLink =
    Regex("""(?:https://open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?|spotify:)(playlist|album)[/:]([A-Za-z0-9]{22})/?(?:[?#]\S*)?""")
private val youTubePlaylistLink =
    Regex("""(?:https://)?(?:www\.|m\.|music\.)?youtube\.com/(?:playlist|watch)\?(?:\S*&)?list=([A-Za-z0-9_-]{10,})(?:[&#]\S*)?""")

/** The public playlist or album that [text] links to, null for anything else. Mixes and private lists are ignored. */
internal fun publicPlaylistLink(text: String): PublicPlaylistLink? {
    val value = text.trim()
    spotifyCollectionLink.matchEntire(value)?.let {
        return PublicPlaylistLink(SyncProvider.SPOTIFY, "spotify:${it.groupValues[1]}:${it.groupValues[2]}")
    }
    youTubePlaylistLink.matchEntire(value)?.let {
        val id = it.groupValues[1]
        return if (id.startsWith("RD")) null else PublicPlaylistLink(SyncProvider.YOUTUBE_MUSIC, id)
    }
    val soundCloud = parseSoundCloudLink(value) as? YouTubeUrlParser.ParsedUrl.Playlist ?: return null
    return PublicPlaylistLink(SyncProvider.SOUNDCLOUD, soundCloud.id)
}

/**
 * A provider collection that is mirrored into a local playlist.
 * [account] ties the link to the account that created it, so another account never overwrites the copy.
 */
@Serializable
data class SyncLink(
    val provider: SyncProvider,
    val account: String,
    val remoteId: String,
    val name: String,
    val liked: Boolean = false,
    val artwork: String? = null,
    val localPlaylistId: String = "",
    val lastSyncedAt: Long = 0,
    val trackCount: Int = 0,
    val unavailable: Int = 0,
    /** For liked songs: provider track to song, so a song unliked here is not liked again. */
    val imported: Map<String, String> = emptyMap(),
) {
    val key: String get() = syncKey(provider, account, remoteId)
}

internal fun syncKey(
    provider: SyncProvider,
    account: String,
    remoteId: String,
): String = "${provider.name}|$account|$remoteId"

internal object SyncLinkCodec {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SyncLink.serializer())

    fun decode(value: String): List<SyncLink> =
        if (value.isBlank()) emptyList() else runCatching { json.decodeFromString(serializer, value) }.getOrDefault(emptyList())

    fun encode(links: List<SyncLink>): String = if (links.isEmpty()) "" else json.encodeToString(serializer, links)
}

/** Replaces the link with the same key. A link that was removed meanwhile stays removed. */
internal fun List<SyncLink>.updated(link: SyncLink): List<SyncLink> = map { if (it.key == link.key) link else it }

/**
 * What liked songs have been imported after this sync: [current] provider keys in provider order, then earlier ones.
 * Earlier keys are kept so a song the provider briefly omits is not liked again.
 */
internal fun importedLikes(
    previous: Map<String, String>,
    current: List<String>,
    added: Map<String, String>,
): Map<String, String> =
    buildMap {
        for (key in current) (previous[key] ?: added[key])?.let { put(key, it) }
        for ((key, songId) in previous) if (key !in this) put(key, songId)
    }

/** Counts added and removed entries, treating repeated songs as separate occurrences. */
internal fun syncChanges(
    previous: List<String>,
    next: List<String>,
): Pair<Int, Int> {
    val remaining = previous.groupingBy { it }.eachCount().toMutableMap()
    var added = 0
    for (id in next) {
        val count = remaining[id] ?: 0
        if (count > 0) remaining[id] = count - 1 else added++
    }
    return added to remaining.values.sum()
}
