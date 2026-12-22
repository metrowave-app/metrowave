package com.metrolist.shared.deviceconnect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.connect
import com.metrolist.shared.generated.resources.device_connect_code_instructions
import com.metrolist.shared.generated.resources.device_connect_code_label
import com.metrolist.shared.generated.resources.device_connect_code_title
import com.metrolist.shared.generated.resources.device_connect_direct_failed
import com.metrolist.shared.generated.resources.device_connect_direct_hint
import com.metrolist.shared.generated.resources.device_connect_manual_starting
import com.metrolist.shared.generated.resources.device_connect_permission_needed
import com.metrolist.shared.generated.resources.device_connect_server_failed
import com.metrolist.shared.generated.resources.device_connect_invalid_qr
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceConnectDirectConnection(
    state: DeviceConnectManager.State,
    onConnect: (String) -> Unit,
    renderQr: @Composable (String) -> Unit,
    scanQr: (@Composable ((String) -> Unit) -> Unit)? = null,
    manualOnly: Boolean,
    onManualPairingVisible: (Boolean) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reportPairingVisibility by rememberUpdatedState(onManualPairingVisible)
    if (expanded && manualOnly) {
        DisposableEffect(Unit) {
            reportPairingVisibility(true)
            onDispose { reportPairingVisibility(false) }
        }
    }
    var address by rememberSaveable { mutableStateOf("") }
    var invalidQr by rememberSaveable { mutableStateOf(false) }
    val localCode =
        remember(state.localAddress, state.serverPort) {
            encodeDeviceConnectPairingCode(state.localAddress, state.serverPort)
        }
    val endpointAddress =
        decodeDeviceConnectPairingCode(address)?.let { "${it.host}:${it.port}" }
            ?: address.trim()
    val endpoint = parseDeviceConnectEndpoint(endpointAddress)
    val connecting =
        state.peers.any {
            it.state == DeviceConnectManager.PeerState.CONNECTING || it.state == DeviceConnectManager.PeerState.HANDSHAKING
        }
    val canConnect = !connecting && state.pairingRequests.isEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { expanded = !expanded }, shapes = ButtonDefaults.shapes()) {
            Text(stringResource(Res.string.device_connect_code_title))
        }
        if (expanded && !state.serverRunning) {
            val status =
                when {
                    state.requiresPermission -> Res.string.device_connect_permission_needed
                    state.serverFailed -> Res.string.device_connect_server_failed
                    else -> Res.string.device_connect_manual_starting
                }
            Text(stringResource(status), style = MaterialTheme.typography.bodySmall)
        }
        if (expanded && state.serverRunning) {
            if (localCode != null) {
                Text(stringResource(Res.string.device_connect_code_instructions), style = MaterialTheme.typography.bodySmall)
                renderQr(localCode)
                SelectionContainer {
                    Text(localCode, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
                }
            } else {
                Text(
                    stringResource(Res.string.device_connect_direct_hint, state.serverPort),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                value = address,
                onValueChange = {
                    address = it
                    invalidQr = false
                },
                label = { Text(stringResource(Res.string.device_connect_code_label)) },
                singleLine = true,
                isError = address.isNotBlank() && endpoint == null,
                modifier = Modifier.fillMaxWidth(),
            )
            if (canConnect) {
                scanQr?.invoke { scanned ->
                    invalidQr = decodeDeviceConnectPairingCode(scanned) == null
                    if (!invalidQr) address = scanned
                }
            }
            if (invalidQr) {
                Text(stringResource(Res.string.device_connect_invalid_qr), color = MaterialTheme.colorScheme.error)
            }
            TextButton(
                onClick = { onConnect(endpointAddress) },
                enabled = endpoint != null && canConnect,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.connect))
            }
        }
        if (state.directConnectionFailed) {
            Text(stringResource(Res.string.device_connect_direct_failed), color = MaterialTheme.colorScheme.error)
        }
    }
}
