package com.metrolist.android.playback

import android.media.AudioDeviceInfo

private const val CAR_CONNECT_WINDOW_MS = 10_000L

/**
 * Cars send Play as soon as they connect, even when the driver was listening to the radio. Such a Play is ignored unless
 * playback was still running when it was last disconnected.
 */
internal class CarAutoPlayGuard(
    private val elapsedRealtimeMs: () -> Long,
) {
    private var connectedAtMs: Long? = null

    fun onCarConnected() {
        connectedAtMs = elapsedRealtimeMs()
    }

    fun blocksPlay(
        playWhenReady: Boolean,
        resumeAllowed: Boolean,
    ): Boolean {
        val connectedAt = connectedAtMs ?: return false
        return !playWhenReady && !resumeAllowed && elapsedRealtimeMs() - connectedAt < CAR_CONNECT_WINDOW_MS
    }
}

internal fun isWirelessAudioOutput(device: AudioDeviceInfo): Boolean =
    device.isSink &&
        device.type in
        setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)

// Controllers a car uses to press Play without a media button.
internal val CAR_CONTROLLER_PACKAGES = setOf("com.google.android.projection.gearhead", "com.android.bluetooth")
