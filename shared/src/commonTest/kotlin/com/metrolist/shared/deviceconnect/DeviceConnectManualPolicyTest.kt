package com.metrolist.shared.deviceconnect

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceConnectManualPolicyTest {
    @Test
    fun manualModeStartsOnlyFromTheOpenPairingPanel() {
        assertTrue(shouldStartDeviceConnectRuntime(enabled = true, manualOnly = false, pairingVisible = false))
        assertFalse(shouldStartDeviceConnectRuntime(enabled = true, manualOnly = true, pairingVisible = false))
        assertTrue(shouldStartDeviceConnectRuntime(enabled = true, manualOnly = true, pairingVisible = true))
        assertFalse(shouldStartDeviceConnectRuntime(enabled = false, manualOnly = true, pairingVisible = true))
    }

    @Test
    fun inactivityStopsOnlyManualModeAndNeverInterruptsPairingOrPlayback() {
        assertTrue(shouldIdleDeviceConnectRuntime(true, true, false, false, false))
        assertFalse(shouldIdleDeviceConnectRuntime(true, true, true, false, false))
        assertFalse(shouldIdleDeviceConnectRuntime(true, true, false, true, false))
        assertFalse(shouldIdleDeviceConnectRuntime(true, true, false, false, true))
        assertFalse(shouldIdleDeviceConnectRuntime(false, true, false, false, false))
        assertFalse(shouldIdleDeviceConnectRuntime(true, false, false, false, false))
    }
}
