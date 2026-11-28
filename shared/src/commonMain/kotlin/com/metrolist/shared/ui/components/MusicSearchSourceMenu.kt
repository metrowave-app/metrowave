package com.metrolist.shared.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.automatic
import com.metrolist.shared.generated.resources.import_provider_spotify
import com.metrolist.shared.generated.resources.import_source_youtube_music
import com.metrolist.shared.generated.resources.music_search_source_soundcloud
import com.metrolist.shared.model.MusicSearchSource
import org.jetbrains.compose.resources.stringResource

@Composable
fun MusicSearchSourceMenu(
    selected: MusicSearchSource,
    onSelect: (MusicSearchSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        val selectedLabel = stringResource(selected.labelResource)
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = selectedLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("▾")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.5f),
        ) {
            MusicSearchSource.entries.forEach { source ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(source.labelResource),
                            color = if (source == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(source)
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
