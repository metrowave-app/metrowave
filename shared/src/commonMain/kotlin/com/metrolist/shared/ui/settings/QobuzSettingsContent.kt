package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.api.qobuz.QobuzBackend
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.qobuz_cd
import com.metrolist.shared.generated.resources.qobuz_enabled
import com.metrolist.shared.generated.resources.qobuz_hires
import com.metrolist.shared.generated.resources.qobuz_summary
import com.metrolist.shared.settings.Settings
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun QobuzSettingsContent() {
    val settings = Settings.shared
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text(stringResource(Res.string.qobuz_enabled), Modifier.weight(1f))
            Switch(settings.qobuzEnabled, onCheckedChange = { settings.qobuzEnabled = it })
        }
        Text(stringResource(Res.string.qobuz_summary))
        if (settings.qobuzEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(settings.qobuzQuality == 6, onClick = { settings.qobuzQuality = 6 }, label = { Text(stringResource(Res.string.qobuz_cd)) })
                FilterChip(settings.qobuzQuality == 27, onClick = { settings.qobuzQuality = 27 }, label = { Text(stringResource(Res.string.qobuz_hires)) })
            }
            // Names are protocol identifiers, shared with the resolver configuration.
            QobuzBackend.entries.forEach { backend ->
                FilterChip(settings.qobuzBackend == backend.name, onClick = { settings.qobuzBackend = backend.name }, label = { Text(backend.name) })
            }
        }
    }
}
