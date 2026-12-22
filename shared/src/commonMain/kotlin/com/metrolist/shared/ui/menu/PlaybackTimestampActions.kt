package com.metrolist.shared.ui.menu

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.copy_url_at_current_time
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.viewmodels.PlayerViewModel
import org.jetbrains.compose.resources.stringResource

@Composable
fun copyPlaybackTimestampMenuAction(
    viewModel: PlayerViewModel,
    songId: String,
    onDismiss: () -> Unit,
): PlayerMenuAction? {
    if (!viewModel.canCopySongLinkAtCurrentTime(songId)) return null
    return PlayerMenuAction(
        icon = MetrolistIcons.Outlined.Link,
        title = stringResource(Res.string.copy_url_at_current_time),
        onClick = {
            if (viewModel.copySongLinkAtCurrentTime(songId)) onDismiss()
        },
    )
}
