package com.metrolist.android.ui.menu

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.AudioFileExportFormat
import com.metrolist.android.playback.downloadFileBaseName
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.audio_export_failed
import com.metrolist.shared.generated.resources.audio_export_saved
import com.metrolist.shared.generated.resources.save_audio_file
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
internal fun rememberAudioFileExportAction(
    song: SongItem,
    canExport: Boolean,
): PlayerMenuAction? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cache: AudioCacheManager = koinInject()
    val savedMessage = stringResource(Res.string.audio_export_saved)
    val errorMessage = stringResource(Res.string.audio_export_failed)
    val format by produceState<AudioFileExportFormat?>(null, song.id, canExport, cache) {
        value = if (canExport) cache.downloadedAudioExportFormat(song.id) else null
    }
    var selectedFormat by rememberSaveable(song.id) { mutableStateOf<AudioFileExportFormat?>(null) }
    var exporting by remember(song.id) { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val selected = selectedFormat
            selectedFormat = null
            if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            if (selected == null) return@rememberLauncherForActivityResult
            exporting = true
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    cache.exportDownloadedAudio(song.id, selected, uri)
                    Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
                } finally {
                    exporting = false
                }
            }
        }
    val output = format?.takeIf { canExport } ?: return null
    return PlayerMenuAction(
        icon = MetrolistIcons.Outlined.Download,
        title = stringResource(Res.string.save_audio_file),
        enabled = !exporting && selectedFormat == null,
        isLoading = exporting,
    ) {
        selectedFormat = output
        try {
            launcher.launch(
                Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(output.mimeType)
                    .putExtra(Intent.EXTRA_TITLE, "${downloadFileBaseName(song)}.${output.extension}"),
            )
        } catch (_: ActivityNotFoundException) {
            selectedFormat = null
            Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
        }
    }
}
