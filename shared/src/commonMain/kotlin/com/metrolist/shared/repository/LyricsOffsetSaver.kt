package com.metrolist.shared.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/** Called on the same dispatcher as the player scope. */
class LyricsOffsetSaver(
    private val scope: CoroutineScope,
    private val save: suspend (mediaId: String, offsetMs: Int) -> Unit,
) {
    private data class PendingSave(
        val offsetMs: Int,
        val job: Job,
    )

    private val pending = mutableMapOf<String, PendingSave>()

    fun schedule(
        mediaId: String,
        offsetMs: Int,
    ) {
        if (!scope.isActive) return
        val previous = pending[mediaId]?.job
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    delay(150.milliseconds)
                    previous?.join()
                    save(mediaId, offsetMs)
                } finally {
                    if (pending[mediaId]?.job === coroutineContext.job) {
                        pending.remove(mediaId)
                    }
                }
            }
        pending[mediaId] = PendingSave(offsetMs, job)
        previous?.cancel()
        job.start()
    }

    suspend fun read(
        mediaId: String,
        load: suspend (String) -> Int,
    ): Int {
        pending[mediaId]?.let { return it.offsetMs }
        val saved = load(mediaId)
        return pending[mediaId]?.offsetMs ?: saved
    }
}
