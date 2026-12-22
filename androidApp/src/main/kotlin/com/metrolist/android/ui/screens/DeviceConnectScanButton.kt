package com.metrolist.android.ui.screens

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.device_connect_scan_qr
import com.metrolist.shared.ui.LocalIsTv
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DeviceConnectScanButton(onScanned: (String) -> Unit) {
    val context = LocalContext.current
    if (LocalIsTv.current || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(onScanned) }
    val label = stringResource(Res.string.device_connect_scan_qr)
    TextButton(
        onClick = {
            launcher.launch(
                ScanOptions()
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setOrientationLocked(false)
                    .setBeepEnabled(false)
                    .setPrompt(label),
            )
        },
        shapes = ButtonDefaults.shapes(),
    ) { Text(label) }
}
