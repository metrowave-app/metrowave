package com.metrolist.shared.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.sponsorblock_skipped
import com.metrolist.shared.playback.sponsorblock.SponsorBlockSkips
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.getString

/** Tells the listener why playback jumped forward. */
@Composable
fun SponsorBlockSnackbar(snackbarHostState: SnackbarHostState) {
    LaunchedEffect(snackbarHostState) {
        SponsorBlockSkips.events.collectLatest {
            snackbarHostState.showSnackbar(getString(Res.string.sponsorblock_skipped))
        }
    }
}
