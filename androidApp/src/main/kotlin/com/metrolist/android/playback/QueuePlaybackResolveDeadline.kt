package com.metrolist.android.playback

import com.metrolist.shared.playback.PlaybackRecoveryBudget
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun <T : Any> withQueuePlaybackResolveDeadline(
    deadlineAtMs: Long,
    nowMs: () -> Long,
    block: suspend () -> T,
): T? {
    val remainingMs = deadlineAtMs - nowMs()
    if (remainingMs <= 0L) return null
    return withTimeoutOrNull(remainingMs) { block() }
}

internal fun queuePlaybackResolveBudget(
    nowMs: Long,
    clientOverrideId: String?,
): PlaybackRecoveryBudget {
    val budget = PlaybackRecoveryBudget.starting(nowMs)
    // Samsung can spend 30 seconds waiting for pre-roll before preparation starts.
    return if (clientOverrideId == "TVHTML5_SAMSUNG") budget.copy(deadlineAtMs = nowMs + 55_000L) else budget
}

private const val QUEUE_START_RETRY_LIMIT_MS = 60_000L

/** Starts a queued song, and tries again for a limited time while [shouldRetry] blames the connection. */
internal suspend fun retryQueueStart(
    nowMs: () -> Long,
    shouldRetry: () -> Boolean,
    awaitNetworkChange: suspend () -> Unit,
    start: suspend () -> Boolean,
): Boolean {
    val stopRetryingAtMs = nowMs() + QUEUE_START_RETRY_LIMIT_MS
    var backoffMs = 1_000L
    while (true) {
        if (start()) return true
        if (!shouldRetry() || nowMs() >= stopRetryingAtMs) return false
        withTimeoutOrNull(backoffMs) { awaitNetworkChange() }
        backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
        if (!shouldRetry()) return false
    }
}
