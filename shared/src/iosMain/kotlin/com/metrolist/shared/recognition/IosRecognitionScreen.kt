package com.metrolist.shared.recognition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.RecognitionHistory
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.listening
import com.metrolist.shared.generated.resources.recognition
import com.metrolist.shared.generated.resources.recognition_failed
import com.metrolist.shared.generated.resources.recognition_history
import com.metrolist.shared.generated.resources.recognition_listening_hint
import com.metrolist.shared.generated.resources.recognition_microphone_permission_description
import com.metrolist.shared.generated.resources.recognition_network_error
import com.metrolist.shared.generated.resources.recognition_no_match_try_clearer_section
import com.metrolist.shared.generated.resources.recognition_service_temporarily_unavailable
import com.metrolist.shared.generated.resources.recognition_too_many_requests
import com.metrolist.shared.generated.resources.recognize_music
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.tap_to_recognize
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.io.IOException
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IosRecognitionScreen(
    database: MusicDatabase,
    playbackController: PlaybackController,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
    bottomContentPadding: Dp = 0.dp,
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<RecognitionStatus>(RecognitionStatus.Ready) }
    val history by remember(database) { database.dao().recognitionHistory() }.collectAsState(emptyList())
    val busy = status == RecognitionStatus.Listening || status == RecognitionStatus.Processing

    fun recognize() {
        if (busy) return
        status = RecognitionStatus.Listening
        scope.launch {
            status =
                try {
                    identify(database, playbackController) { status = RecognitionStatus.Processing }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    RecognitionStatus.Error(recognitionError(error))
                }
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = bottomContentPadding),
    ) {
        item {
            IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.back))
            }
        }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(Res.string.recognition), style = MaterialTheme.typography.headlineMedium)
                Icon(MetrolistIcons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(72.dp))
                when (val current = status) {
                    RecognitionStatus.Listening -> {
                        CircularProgressIndicator()
                        Text(stringResource(Res.string.listening))
                        Text(stringResource(Res.string.recognition_listening_hint), textAlign = TextAlign.Center)
                    }

                    RecognitionStatus.Processing -> {
                        CircularProgressIndicator()
                    }

                    is RecognitionStatus.Success -> {
                        val result = current.result
                        Text(result.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Text(result.artist, textAlign = TextAlign.Center)
                        Button(onClick = { onSearch("${result.artist} ${result.title}") }) {
                            Text(stringResource(Res.string.search))
                        }
                    }

                    is RecognitionStatus.NoMatch -> {
                        Text(current.message, textAlign = TextAlign.Center)
                    }

                    is RecognitionStatus.Error -> {
                        Text(current.message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                    }

                    RecognitionStatus.Ready -> {
                        Text(stringResource(Res.string.tap_to_recognize))
                    }
                }
                if (!busy) {
                    TextButton(onClick = ::recognize) { Text(stringResource(Res.string.recognize_music)) }
                }
            }
        }
        if (history.isNotEmpty()) {
            item {
                Text(
                    stringResource(Res.string.recognition_history),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(history, key = { it.id }) { entry ->
                ListItem(
                    headlineContent = { Text(entry.title) },
                    supportingContent = { Text(entry.artist) },
                    trailingContent = {
                        IconButton(onClick = { onSearch("${entry.artist} ${entry.title}") }) {
                            Icon(MetrolistIcons.Outlined.Search, entry.title)
                        }
                    },
                )
            }
        }
    }
}

private suspend fun identify(
    database: MusicDatabase,
    playbackController: PlaybackController,
    onProcessing: () -> Unit,
): RecognitionStatus {
    if (!requestMicrophoneAccess()) {
        return RecognitionStatus.Error(getString(Res.string.recognition_microphone_permission_description))
    }
    // The microphone would otherwise hear our own playback.
    if (playbackController.state.value.isPlaying) playbackController.togglePlayPause()
    val samples = recordRecognitionSample() ?: return RecognitionStatus.Error(getString(Res.string.recognition_failed))
    onProcessing()
    val signature = ShazamSignatureGenerator.fromI16(samples)
    val result =
        IosShazamClient.recognize(signature, samples.size / 2 * 1000L / RECOGNITION_SAMPLE_RATE)
            ?: return RecognitionStatus.NoMatch(getString(Res.string.recognition_no_match_try_clearer_section))
    database.dao().insert(
        RecognitionHistory(
            trackId = result.trackId.ifBlank { "${result.title}:${result.artist}" },
            title = result.title,
            artist = result.artist,
            album = result.album,
            coverArtUrl = result.coverArtUrl,
            coverArtHqUrl = result.coverArtHqUrl,
            genre = result.genre,
            releaseDate = result.releaseDate,
            label = result.label,
            shazamUrl = result.shazamUrl,
            isrc = result.isrc,
        ),
    )
    return RecognitionStatus.Success(result)
}

private suspend fun recognitionError(error: Exception): String =
    getString(
        when {
            error is ShazamHttpException && error.status == 429 -> Res.string.recognition_too_many_requests
            error is ShazamHttpException && error.status >= 500 -> Res.string.recognition_service_temporarily_unavailable
            error is IOException -> Res.string.recognition_network_error
            else -> Res.string.recognition_failed
        },
    )
