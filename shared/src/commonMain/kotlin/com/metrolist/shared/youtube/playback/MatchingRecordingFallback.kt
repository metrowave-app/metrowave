package com.metrolist.shared.youtube.playback

import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.shared.api.SoundCloudDownloadException
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CancellationException

/**
 * Runs [primary] and, only when the track is restricted in this region, resolves another catalog's copy of the recording.
 * Without a usable copy the original failure is rethrown, because it names the track the listener asked for.
 */
internal suspend fun <T> withMatchingRecording(
    primary: suspend () -> T,
    isRestricted: suspend () -> Boolean,
    findMatch: suspend () -> SongItem?,
    resolveMatch: suspend (SongItem) -> T,
): T {
    val failure =
        try {
            return primary()
        } catch (error: SoundCloudDownloadException) {
            error
        } catch (error: StreamResolveException) {
            if (error.reason != StreamResolveException.Reason.UNAVAILABLE &&
                error.reason != StreamResolveException.Reason.NO_PLAYABLE_STREAM
            ) {
                throw error
            }
            error
        }
    val resource =
        try {
            if (isRestricted()) findMatch()?.let { resolveMatch(it) } else null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    return resource ?: throw failure
}
