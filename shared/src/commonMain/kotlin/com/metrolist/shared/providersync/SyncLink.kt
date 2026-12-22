package com.metrolist.shared.providersync

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
enum class SyncProvider { SPOTIFY, SOUNDCLOUD }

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

internal const val AUTO_SYNC_INTERVAL_MS = 6 * 60 * 60 * 1000L

internal fun SyncLink.isDue(now: Long): Boolean = now - lastSyncedAt >= AUTO_SYNC_INTERVAL_MS || now < lastSyncedAt
