@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.metrolist.shared.api.addons.AddonException
import com.metrolist.shared.api.addons.AddonIssue
import com.metrolist.shared.api.addons.BitChordAddons
import com.metrolist.shared.api.addons.InstalledAddon
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.ui.icons.MetrolistIcons
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AddonSettingsContent() {
    val addons = BitChordAddons.installed
    var adding by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<InstalledAddon?>(null) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.bitchord_addon_priority), style = MaterialTheme.typography.bodyMedium)
        FilledTonalButton(onClick = { adding = true }, shapes = ButtonDefaults.shapes()) {
            Icon(MetrolistIcons.Outlined.Extension, null, Modifier.padding(end = 8.dp).size(18.dp))
            Text(stringResource(Res.string.bitchord_addon_add))
        }
        addons.forEachIndexed { index, addon ->
            key(addon.key) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(addon.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    listOf(Url(addon.base).host, addon.version).filter(String::isNotBlank).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            val enableLabel = stringResource(Res.string.bitchord_addon_enable, addon.name)
                            Switch(
                                checked = addon.enabled,
                                onCheckedChange = { enabled -> updateAddon(addon.key) { it.copy(enabled = enabled) } },
                                modifier = Modifier.semantics { contentDescription = enableLabel },
                            )
                        }
                        if (!addon.allowsDownloads) {
                            Text(
                                stringResource(Res.string.bitchord_addon_stream_only),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (addon.requiresLossless) {
                            Text(
                                stringResource(Res.string.bitchord_addon_lossless_route),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        val options = addon.qualitySetting?.options.orEmpty()
                        if (options.isNotEmpty()) {
                            var expanded by remember { mutableStateOf(false) }
                            androidx.compose.foundation.layout.Box {
                                TextButton(onClick = { expanded = true }) {
                                    val selected = addon.quality ?: addon.qualitySetting?.default
                                    Text(
                                        stringResource(
                                            Res.string.bitchord_addon_quality,
                                            options[selected] ?: selected ?: stringResource(Res.string.audio_quality_auto),
                                        ),
                                    )
                                }
                                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                    val choices = listOf(null to stringResource(Res.string.audio_quality_auto)) + options.toList()
                                    choices.forEach { (value, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                expanded = false
                                                updateAddon(addon.key) { it.copy(quality = value) }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { moveAddon(addon.key, -1) }, enabled = index > 0) {
                                Icon(MetrolistIcons.Outlined.KeyboardArrowUp, stringResource(Res.string.move_up))
                            }
                            IconButton(onClick = { moveAddon(addon.key, 1) }, enabled = index < addons.lastIndex) {
                                Icon(MetrolistIcons.Outlined.KeyboardArrowDown, stringResource(Res.string.move_down))
                            }
                            IconButton(onClick = { remove = addon }) {
                                Icon(MetrolistIcons.Outlined.Delete, stringResource(Res.string.remove))
                            }
                        }
                    }
                }
            }
        }
    }
    if (adding) AddonAddressDialog { adding = false }
    remove?.let { addon ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(stringResource(Res.string.bitchord_addon_remove, addon.name)) },
            confirmButton = {
                TextButton(onClick = {
                    BitChordAddons.edit { list -> list.filterNot { it.key == addon.key } }
                    remove = null
                }) { Text(stringResource(Res.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

private fun updateAddon(
    key: String,
    change: (InstalledAddon) -> InstalledAddon,
) = BitChordAddons.edit { list -> list.map { if (it.key == key) change(it) else it } }

private fun moveAddon(
    key: String,
    offset: Int,
) = BitChordAddons.edit { list ->
    val index = list.indexOfFirst { it.key == key }
    val target = index + offset
    if (index !in list.indices || target !in list.indices) list else list.toMutableList().apply { add(target, removeAt(index)) }
}

@Composable
private fun AddonAddressDialog(onClose: () -> Unit) {
    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AddonIssue?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(MetrolistIcons.Outlined.Extension, null) },
        title = { Text(stringResource(Res.string.bitchord_addon_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        address = it
                        error = null
                    },
                    label = { Text(stringResource(Res.string.bitchord_addon_url)) },
                    enabled = !busy,
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                error?.let {
                    val message =
                        when (it) {
                            AddonIssue.ADDRESS -> Res.string.bitchord_addon_invalid_url
                            AddonIssue.MANIFEST -> Res.string.bitchord_addon_invalid_manifest
                            AddonIssue.AUTH -> Res.string.bitchord_addon_auth
                            AddonIssue.DUPLICATE -> Res.string.bitchord_addon_duplicate
                            AddonIssue.NETWORK -> Res.string.bitchord_addon_network
                        }
                    Text(stringResource(message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (busy) LoadingIndicator(modifier = Modifier.size(32.dp))
            }
        },
        confirmButton = {
            Button(
                enabled = address.isNotBlank() && !busy,
                shapes = ButtonDefaults.shapes(),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            BitChordAddons.install(BitChordAddons.client.inspect(address))
                            onClose()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: AddonException) {
                            error = e.issue
                        } catch (_: Exception) {
                            error = AddonIssue.NETWORK
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(Res.string.add)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(Res.string.cancel)) } },
    )
}
