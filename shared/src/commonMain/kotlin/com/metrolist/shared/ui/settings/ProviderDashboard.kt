@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.metrolist.shared.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.provider_auto_sync
import com.metrolist.shared.generated.resources.provider_auto_sync_description
import com.metrolist.shared.generated.resources.provider_days_ago
import com.metrolist.shared.generated.resources.provider_hours_ago
import com.metrolist.shared.generated.resources.provider_import_all
import com.metrolist.shared.generated.resources.provider_import_on_sign_in
import com.metrolist.shared.generated.resources.provider_import_on_sign_in_description
import com.metrolist.shared.generated.resources.provider_just_now
import com.metrolist.shared.generated.resources.provider_keep_synced
import com.metrolist.shared.generated.resources.provider_minutes_ago
import com.metrolist.shared.generated.resources.provider_not_synced
import com.metrolist.shared.generated.resources.provider_stop_sync
import com.metrolist.shared.generated.resources.provider_sync_account_changed
import com.metrolist.shared.generated.resources.provider_sync_all
import com.metrolist.shared.generated.resources.provider_sync_changes
import com.metrolist.shared.generated.resources.provider_sync_description
import com.metrolist.shared.generated.resources.provider_sync_failed
import com.metrolist.shared.generated.resources.provider_sync_no_matches
import com.metrolist.shared.generated.resources.provider_sync_remote_empty
import com.metrolist.shared.generated.resources.provider_sync_title
import com.metrolist.shared.generated.resources.provider_synced_at
import com.metrolist.shared.generated.resources.provider_syncing
import com.metrolist.shared.generated.resources.provider_unavailable
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.providersync.ProviderSync
import com.metrolist.shared.providersync.SyncFailure
import com.metrolist.shared.providersync.SyncLink
import com.metrolist.shared.providersync.SyncProvider
import com.metrolist.shared.providersync.SyncStatus
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

internal val SpotifyAccent = Color(0xFF1DB954)
internal val SoundCloudAccent = Color(0xFFFF5500)
internal val YouTubeMusicAccent = Color(0xFFFF0033)

internal const val PROVIDER_PAGE_SIZE = 10

/** A tinted gradient keeps theme text readable while still carrying the provider colour. */
@Composable
internal fun providerBrush(accent: Color): Brush = Brush.linearGradient(listOf(accent.copy(alpha = 0.24f), accent.copy(alpha = 0.04f)))

@Composable
internal fun ProviderHero(
    accent: Color,
    icon: ImageVector,
    title: String,
    subtitle: String,
    avatar: String? = null,
    stats: List<String> = emptyList(),
    actions: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .background(providerBrush(accent))
            .padding(20.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
                if (avatar != null) AsyncImage(url = avatar, modifier = Modifier.size(64.dp), shape = CircleShape)
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        if (stats.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stats.forEach { stat ->
                    Text(
                        stat,
                        style = MaterialTheme.typography.labelLarge,
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            actions()
        }
    }
}

@Composable
internal fun ProviderPanel(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
internal fun ProviderToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked, onCheckedChange)
    }
}

@Composable
internal fun ProviderSyncPanel(
    provider: SyncProvider,
    providerName: String,
    account: String?,
) {
    val statuses by ProviderSync.statuses.collectAsState()
    val links = ProviderSync.links.filter { it.provider == provider && it.account == account }
    val running = links.any { statuses[it.key] == SyncStatus.Running }
    ProviderPanel {
        Text(stringResource(Res.string.provider_sync_title), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { ProviderSync.importAll(provider) }) {
                Icon(MetrolistIcons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(Res.string.provider_import_all), Modifier.padding(start = 8.dp))
            }
            FilledTonalButton(enabled = !running && links.isNotEmpty(), onClick = { links.forEach(ProviderSync::sync) }) {
                Icon(MetrolistIcons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(Res.string.provider_sync_all), Modifier.padding(start = 8.dp))
            }
        }
        if (running) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        ProviderToggleRow(
            title = stringResource(Res.string.provider_import_on_sign_in),
            description = stringResource(Res.string.provider_import_on_sign_in_description),
            checked = Settings.shared.providerImportOnSignIn,
            onCheckedChange = { Settings.shared.providerImportOnSignIn = it },
        )
        ProviderToggleRow(
            title = stringResource(Res.string.provider_auto_sync),
            description = stringResource(Res.string.provider_auto_sync_description),
            checked = Settings.shared.providerAutoSync,
            onCheckedChange = {
                Settings.shared.providerAutoSync = it
                ProviderSync.autoSync()
            },
        )
        Text(
            stringResource(Res.string.provider_sync_description, providerName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ProviderArtwork(
    url: String?,
    fallback: ImageVector,
    accent: Color,
    size: Dp,
) {
    val shape = RoundedCornerShape(size / 5)
    Box(Modifier.size(size).clip(shape).background(providerBrush(accent)), contentAlignment = Alignment.Center) {
        Icon(fallback, contentDescription = null, modifier = Modifier.size(size / 2))
        if (url != null) AsyncImage(url = url, modifier = Modifier.size(size), shape = shape)
    }
}

/** One playlist or the liked songs. [link] is the stored sync link, null when not synced. */
@Composable
internal fun ProviderCollectionCard(
    title: String,
    subtitle: String?,
    artwork: String?,
    fallback: ImageVector,
    accent: Color,
    enabled: Boolean,
    link: SyncLink?,
    canSync: Boolean,
    onOpen: () -> Unit,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    onToggleSync: () -> Unit,
) {
    Card(
        onClick = onOpen,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ProviderArtwork(artwork, fallback, accent, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (link != null) ProviderSyncStatus(link)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onPlay != null) {
                    ProviderAction(stringResource(Res.string.play), MetrolistIcons.Filled.PlayArrow, enabled, onPlay)
                }
                if (onShuffle != null) {
                    ProviderAction(stringResource(Res.string.shuffle), MetrolistIcons.Filled.Shuffle, enabled, onShuffle)
                }
                ProviderSyncButton(link, canSync, onToggleSync)
            }
        }
    }
}

@Composable
internal fun ProviderSyncButton(
    link: SyncLink?,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    ProviderAction(
        stringResource(if (link == null) Res.string.provider_keep_synced else Res.string.provider_stop_sync),
        MetrolistIcons.Outlined.Sync,
        enabled,
        onToggle,
    )
}

@Composable
internal fun ProviderAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(enabled = enabled, onClick = onClick, contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
internal fun ProviderPrimaryAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(enabled = enabled, onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
internal fun ProviderSyncStatus(link: SyncLink) {
    val statuses by ProviderSync.statuses.collectAsState()
    val status = statuses[link.key]
    val text =
        when (status) {
            SyncStatus.Running -> {
                stringResource(Res.string.provider_syncing)
            }

            is SyncStatus.Done -> {
                stringResource(Res.string.provider_sync_changes, status.added, status.removed)
            }

            is SyncStatus.Failed -> {
                stringResource(
                    when (status.reason) {
                        SyncFailure.ACCOUNT_CHANGED -> Res.string.provider_sync_account_changed
                        SyncFailure.REMOTE_EMPTY -> Res.string.provider_sync_remote_empty
                        SyncFailure.NO_MATCHES -> Res.string.provider_sync_no_matches
                        SyncFailure.OTHER -> Res.string.provider_sync_failed
                    },
                )
            }

            null -> {
                if (link.lastSyncedAt == 0L) {
                    stringResource(Res.string.provider_not_synced)
                } else {
                    stringResource(Res.string.provider_synced_at, relativeTime(link.lastSyncedAt))
                }
            }
        }
    val missing = if (link.unavailable > 0) " · " + stringResource(Res.string.provider_unavailable, link.unavailable) else ""
    if (status == SyncStatus.Running) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    Text(
        text + missing,
        style = MaterialTheme.typography.labelMedium,
        color = if (status is SyncStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun relativeTime(timestamp: Long): String {
    val minutes = ((Clock.System.now().toEpochMilliseconds() - timestamp) / 60_000).coerceAtLeast(0).toInt()
    return when {
        minutes < 1 -> stringResource(Res.string.provider_just_now)
        minutes < 60 -> stringResource(Res.string.provider_minutes_ago, minutes)
        minutes < 24 * 60 -> stringResource(Res.string.provider_hours_ago, minutes / 60)
        else -> stringResource(Res.string.provider_days_ago, minutes / (24 * 60))
    }
}

@Composable
internal fun ProviderSearchField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(MetrolistIcons.Outlined.Search, contentDescription = null) },
        singleLine = true,
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth(),
    )
}
