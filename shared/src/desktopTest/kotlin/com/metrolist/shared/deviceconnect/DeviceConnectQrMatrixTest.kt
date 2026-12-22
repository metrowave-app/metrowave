package com.metrolist.shared.deviceconnect

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DeviceConnectQrMatrixTest {
    @Test
    fun qrImageDecodesToTheSameLanEndpointAsThePrintedCode() {
        val code = assertNotNull(encodeDeviceConnectPairingCode("192.168.4.5", 42190))
        val matrix = deviceConnectQrMatrix(code)
        val scale = 5
        val width = matrix.width * scale
        val height = matrix.height * scale
        val pixels =
            IntArray(width * height) { index ->
                if (matrix[(index % width) / scale, (index / width) / scale]) 0xff000000.toInt() else 0xffffffff.toInt()
            }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels)))
        val scanned = QRCodeReader().decode(bitmap).text
        assertEquals(code, scanned)
        assertEquals(DeviceConnectEndpoint("192.168.4.5", 42190), decodeDeviceConnectPairingCode(scanned))
    }
}
