package com.metrolist.shared.deviceconnect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DeviceConnectPairingCodeTest {
    @Test
    fun privateEndpointsRoundTripAsFormattedOrCompactCodes() {
        for ((host, port) in listOf("10.0.0.1" to 1, "192.168.1.44" to 65535, "100.80.1.90" to 8056)) {
            val code = assertNotNull(encodeDeviceConnectPairingCode(host, port))
            val endpoint = DeviceConnectEndpoint(host, port)
            assertEquals(endpoint, decodeDeviceConnectPairingCode(code))
            assertEquals(endpoint, decodeDeviceConnectPairingCode("  ${code.lowercase()}  "))
            assertEquals(endpoint, decodeDeviceConnectPairingCode(code.removeRange(9, 10)))
        }
    }

    @Test
    fun rejectsTyposAndUnrelatedQrContents() {
        val code = assertNotNull(encodeDeviceConnectPairingCode("172.16.0.22", 12345))
        assertNull(decodeDeviceConnectPairingCode(code.dropLast(1) + if (code.last() == '0') '1' else '0'))
        assertNull(decodeDeviceConnectPairingCode(code.replaceRange(9, 10, ":")))
        assertNull(decodeDeviceConnectPairingCode(code.replaceFirst("MW1", "MW2")))
        assertNull(decodeDeviceConnectPairingCode("https://soundcloud.com/example"))
    }

    @Test
    fun neverProducesCodesForPublicAddressesOrInvalidPorts() {
        assertNull(encodeDeviceConnectPairingCode("8.8.8.8", 443))
        assertNull(encodeDeviceConnectPairingCode("127.0.0.1", 443))
        assertNull(encodeDeviceConnectPairingCode("192.168.1.1", 65536))
        assertNull(encodeDeviceConnectPairingCode("[fd00::1]", 4000))
        assertNull(decodeDeviceConnectPairingCode("MW1-08104-0G0DVN"))
        assertNull(decodeDeviceConnectPairingCode("MW1-60N02-0A0003"))
    }
}
