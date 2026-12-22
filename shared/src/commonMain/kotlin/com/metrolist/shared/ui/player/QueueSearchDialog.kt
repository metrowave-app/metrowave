package com.metrolist.shared.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.queue
import com.metrolist.shared.generated.resources.search_no_results
import com.metrolist.shared.generated.resources.search_songs
import com.metrolist.shared.ui.components.AlertDialog
import org.jetbrains.compose.resources.stringResource

private val queueSearchWhitespace = Regex("\\s+")

internal fun queueSearchResults(
    tracks: List<QueueTrack>,
    query: String,
): List<IndexedValue<QueueTrack>> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    val terms = trimmed.split(queueSearchWhitespace)
    return tracks.withIndex().filter { (_, track) ->
        track.entryKey >= 0L &&
            terms.all { term -> track.title.contains(term, ignoreCase = true) || track.artist.contains(term, ignoreCase = true) }
    }
}

internal fun queueSearchListIndex(
    tracks: List<QueueTrack>,
    entryKey: Long,
    headerCount: Int,
): Int? =
    tracks
        .indexOfFirst { it.entryKey >= 0L && it.entryKey == entryKey }
        .takeIf { it >= 0 }
        ?.plus(headerCount)

@Composable
internal fun QueueSearchDialog(
    tracks: List<QueueTrack>,
    onDismiss: () -> Unit,
    onSelect: (Long) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val results = remember(tracks, query) { queueSearchResults(tracks, query) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.queue)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(Res.string.search_songs)) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    singleLine = true,
                )
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                if (query.isNotBlank()) {
                    if (results.isEmpty()) {
                        Text(
                            stringResource(Res.string.search_no_results),
                            modifier = Modifier.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 224.dp),
                        ) {
                            items(results, key = { it.value.entryKey }) { (index, track) ->
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelect(track.entryKey) }
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        (index + 1).toString(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            track.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        if (track.artist.isNotBlank()) {
                                            Text(
                                                track.artist,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
        },
    )
}
