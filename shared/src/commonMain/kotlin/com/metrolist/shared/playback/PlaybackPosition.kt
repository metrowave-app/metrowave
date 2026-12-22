package com.metrolist.shared.playback

const val LOCAL_PLAYBACK_POSITION_SAMPLE_WINDOW_MS = 1_500L

fun interpolatePlaybackPosition(
    sampledPositionMs: Long,
    elapsedRealtimeMs: Long,
    playbackSpeed: Float,
    durationMs: Long,
    isCasting: Boolean = false,
): Long {
    val sampled = sampledPositionMs.coerceAtLeast(0L)
    if (durationMs <= 0L) return sampled
    val boundedSample = sampled.coerceAtMost(durationMs)
    val elapsed = elapsedRealtimeMs.coerceAtLeast(0L)
    val sampleAge = if (isCasting) elapsed else elapsed.coerceAtMost(LOCAL_PLAYBACK_POSITION_SAMPLE_WINDOW_MS)
    val speed = playbackSpeed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val increment = (sampleAge.toDouble() * speed).toLong()
    val remaining = durationMs - boundedSample
    return if (increment >= remaining) durationMs else boundedSample + increment
}
