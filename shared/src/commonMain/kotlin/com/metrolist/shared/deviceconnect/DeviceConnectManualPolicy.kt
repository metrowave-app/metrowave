package com.metrolist.shared.deviceconnect

internal fun shouldStartDeviceConnectRuntime(enabled: Boolean, manualOnly: Boolean, pairingVisible: Boolean): Boolean =
    enabled && (!manualOnly || pairingVisible)

internal fun shouldIdleDeviceConnectRuntime(
    manualOnly: Boolean,
    serverRunning: Boolean,
    pairingVisible: Boolean,
    pairingOrConnecting: Boolean,
    playbackSessionActive: Boolean,
): Boolean = manualOnly && serverRunning && !pairingVisible && !pairingOrConnecting && !playbackSessionActive
