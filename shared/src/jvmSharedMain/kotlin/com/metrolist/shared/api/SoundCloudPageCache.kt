package com.metrolist.shared.api

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SoundCloudPageCache<K, V : Any>(
    capacity: Int,
    private val ttlNanos: Long,
    private val now: () -> Long = System::nanoTime,
) {
    private class Slot<V> {
        val mutex = Mutex()
        var value: V? = null
        var loadedAt = 0L
    }

    private val entries =
        object : LinkedHashMap<K, Slot<V>>(capacity, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Slot<V>>?): Boolean = size > capacity
        }

    suspend fun get(
        key: K,
        refresh: Boolean = false,
        load: suspend () -> V,
    ): V {
        val slot = synchronized(entries) { entries.getOrPut(key) { Slot() } }
        return slot.mutex.withLock {
            if (!refresh && now() - slot.loadedAt < ttlNanos) slot.value?.let { return@withLock it }
            slot.value = null
            load().also {
                slot.value = it
                slot.loadedAt = now()
            }
        }
    }
}
