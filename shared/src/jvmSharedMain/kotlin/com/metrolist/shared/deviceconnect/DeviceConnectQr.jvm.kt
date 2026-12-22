package com.metrolist.shared.deviceconnect

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.device_connect_qr_description
import org.jetbrains.compose.resources.stringResource
import kotlin.math.floor

@Composable
fun DeviceConnectQr(code: String) {
    val matrix = remember(code) { deviceConnectQrMatrix(code) }
    val description = stringResource(Res.string.device_connect_qr_description)
    Canvas(Modifier.size(168.dp).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val cell = floor(size.minDimension / matrix.width)
        if (cell < 1f) return@Canvas
        val left = floor((size.width - matrix.width * cell) / 2f)
        val top = floor((size.height - matrix.height * cell) / 2f)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) {
                    drawRect(Color.Black, Offset(left + x * cell, top + y * cell), Size(cell, cell))
                }
            }
        }
    }
}
