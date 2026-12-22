@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.api.SoundCloudCatalog
import com.metrolist.shared.api.SoundCloudKind
import com.metrolist.shared.api.TrackComment
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.error_unknown
import com.metrolist.shared.generated.resources.nothing_to_show
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.sc_comments
import com.metrolist.shared.generated.resources.sc_moment
import com.metrolist.shared.generated.resources.sc_more_comments
import com.metrolist.shared.generated.resources.sc_newest
import com.metrolist.shared.generated.resources.sc_oldest
import com.metrolist.shared.generated.resources.unknown
import com.metrolist.shared.playback.LocalPlayerSession
import com.metrolist.shared.playback.PlayerSession
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.utils.formatDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource

private enum class CommentOrder { NEWEST, OLDEST, MOMENT }

@Composable
internal fun commentsAction(): (() -> Unit)? {
    val session = LocalPlayerSession.current ?: return null
    val song by session.currentSong.collectAsState()
    val id = song?.id ?: return null
    if (!id.startsWith(SoundCloudKind.TRACK.prefix)) return null
    var open by remember(id) { mutableStateOf(false) }
    if (open) key(id) { CommentSheet(id, session) { open = false } }
    return { open = true }
}

@Composable
private fun CommentSheet(
    id: String,
    session: PlayerSession,
    dismiss: () -> Unit,
) {
    var order by remember { mutableStateOf(CommentOrder.NEWEST) }
    var rows by remember { mutableStateOf(emptyList<TrackComment>()) }
    var next by remember { mutableStateOf<String?>(null) }
    val loadedPages = remember { mutableSetOf<String>() }
    var request by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(request) {
        loading = true
        failed = false
        try {
            val page = SoundCloudCatalog.comments(id, next)
            rows = (rows + page.items).distinctBy { it.id }
            next?.let(loadedPages::add)
            next = page.next?.takeUnless(loadedPages::contains)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    val sorted =
        remember(rows, order) {
            when (order) {
                CommentOrder.NEWEST -> rows.sortedByDescending { it.date ?: Long.MIN_VALUE }
                CommentOrder.OLDEST -> rows.sortedBy { it.date ?: Long.MAX_VALUE }
                CommentOrder.MOMENT -> rows.filter { it.position != null }.sortedBy { it.position }
            }
        }
    val visible =
        if (order == CommentOrder.MOMENT) {
            val seconds by remember(session) {
                session.currentPosition.map { it / 1000 }.distinctUntilChanged()
            }.collectAsState(session.currentPositionMs() / 1000)
            remember(sorted, seconds) {
                val first = sorted.lowerBound((seconds - 4) * 1000)
                sorted.subList(first, sorted.lowerBound((seconds + 1) * 1000))
            }
        } else {
            sorted
        }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.sc_comments), style = MaterialTheme.typography.headlineSmall)
            val labels =
                listOf(stringResource(Res.string.sc_newest), stringResource(Res.string.sc_oldest), stringResource(Res.string.sc_moment))
            ButtonGroup(
                overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                CommentOrder.entries.forEachIndexed { index, choice ->
                    customItem(
                        buttonGroupContent = {
                            ToggleButton(
                                checked = order == choice,
                                onCheckedChange = { order = choice },
                                shapes =
                                    when (index) {
                                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                            ) { Text(labels[index], maxLines = 1, softWrap = false) }
                        },
                        menuContent = { DropdownMenuItem(text = { Text(labels[index]) }, onClick = { order = choice }) },
                    )
                }
            }
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(visible, key = { it.id }, contentType = { "comment" }) { comment ->
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    Text(comment.author.take(1))
                                    if (comment.avatar != null) AsyncImage(comment.avatar, Modifier.size(36.dp), shape = CircleShape)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    comment.author.ifBlank { stringResource(Res.string.unknown) },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(comment.body)
                            }
                            comment.position?.let { ms ->
                                TextButton(onClick = { session.seekTo(ms) }) { Text(formatDuration(ms)) }
                            }
                        }
                    }
                }
                if (!loading && !failed && visible.isEmpty()) item { Text(stringResource(Res.string.nothing_to_show)) }
                if (failed) item { Text(stringResource(Res.string.error_unknown)) }
            }
            if (loading) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            } else if (failed || next != null) {
                FilledTonalButton(onClick = { request++ }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(if (failed) Res.string.retry else Res.string.sc_more_comments))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun List<TrackComment>.lowerBound(position: Long): Int {
    var low = 0
    var high = size
    while (low < high) {
        val mid = low + (high - low) / 2
        if (requireNotNull(this[mid].position) < position) low = mid + 1 else high = mid
    }
    return low
}
