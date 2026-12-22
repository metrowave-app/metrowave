package com.metrolist.shared.deviceconnect

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

internal fun deviceConnectQrMatrix(code: String) = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 1, 1)
