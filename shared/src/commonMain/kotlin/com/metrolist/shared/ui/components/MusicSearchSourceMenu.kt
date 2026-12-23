package com.metrolist.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.automatic
import com.metrolist.shared.generated.resources.import_provider_spotify
import com.metrolist.shared.generated.resources.import_source_youtube_music
import com.metrolist.shared.generated.resources.integrations
import com.metrolist.shared.generated.resources.music_search_source_soundcloud
import com.metrolist.shared.generated.resources.soundcloud_account
import com.metrolist.shared.model.MusicSearchSource
import com.metrolist.shared.model.catalogSource
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.icons.MetrolistIconsBrand
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MusicSearchSourceMenu(
    selected: MusicSearchSource,
    onSelect: (MusicSearchSource) -> Unit,
    inFloatingBar: Boolean = false,
    onOpenIntegrations: (() -> Unit)? = null,
    onOpenSoundCloudAccount: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton(
            onClick = { expanded = !expanded },
            modifier = if (inFloatingBar) Modifier.fillMaxWidth() else Modifier.widthIn(max = 224.dp),
            colors =
                if (inFloatingBar) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = LocalContentColor.current,
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                },
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    selected.catalogSource.icon,
                    contentDescription = if (compact) stringResource(selected.catalogSource.labelResource) else null,
                    modifier = Modifier.size(18.dp),
                )
                if (!compact) {
                    Text(
                        text = stringResource(selected.catalogSource.labelResource),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Icon(
                    MetrolistIcons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 192.dp),
        ) {
            MusicSearchSource.entries.filter { it != MusicSearchSource.AUTO }.forEach { source ->
                val active = source == selected.catalogSource
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(source.labelResource),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    leadingIcon = { Icon(source.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (active) Icon(MetrolistIcons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    modifier = Modifier.semantics { this.selected = active },
                    onClick = {
                        expanded = false
                        onSelect(source)
                    },
                )
            }
            if (onOpenSoundCloudAccount != null || onOpenIntegrations != null) HorizontalDivider()
            if (onOpenSoundCloudAccount != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.soundcloud_account)) },
                    leadingIcon = { Icon(MetrolistIconsBrand.SoundCloud, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    onClick = {
                        expanded = false
                        onOpenSoundCloudAccount()
                    },
                )
            }
            if (onOpenIntegrations != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.integrations)) },
                    leadingIcon = { Icon(MetrolistIcons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    onClick = {
                        expanded = false
                        onOpenIntegrations()
                    },
                )
            }
        }
    }
}

private val MusicSearchSource.labelResource
    get() =
        when (this) {
            MusicSearchSource.AUTO -> Res.string.automatic
            MusicSearchSource.YOUTUBE_MUSIC -> Res.string.import_source_youtube_music
            MusicSearchSource.SPOTIFY -> Res.string.import_provider_spotify
            MusicSearchSource.SOUNDCLOUD -> Res.string.music_search_source_soundcloud
        }

private val MusicSearchSource.icon
    get() =
        when (this) {
            MusicSearchSource.AUTO -> MetrolistIcons.Outlined.AutoAwesome
            MusicSearchSource.YOUTUBE_MUSIC -> MetrolistIconsBrand.YouTubeMusic
            MusicSearchSource.SPOTIFY -> MetrolistIconsBrand.Spotify
            MusicSearchSource.SOUNDCLOUD -> MetrolistIconsBrand.SoundCloud
        }
