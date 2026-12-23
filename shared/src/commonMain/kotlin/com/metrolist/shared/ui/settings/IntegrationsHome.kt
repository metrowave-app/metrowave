/*
 * Metrolist Project (C) 2026
 * IntegrationCard layout adapted from JustNotesa/Meld.
 * SPDX-License-Identifier: GPL-3.0-only
 * https://github.com/JustNotesa/Meld
 */
@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.integrations
import com.metrolist.shared.generated.resources.provider_connect
import com.metrolist.shared.generated.resources.provider_connected
import com.metrolist.shared.generated.resources.provider_synced_count
import com.metrolist.shared.providersync.ProviderSync
import com.metrolist.shared.providersync.SyncProvider
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.utils.segmentedGroupShape
import com.metrolist.shared.ui.utils.toPolygonShape
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IntegrationsHome(
    registry: SettingsUiRegistry,
    host: SharedIntegrationsHost,
    openPage: (SettingsPageId) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(
                        stringResource(Res.string.integrations),
                        fontWeight = MaterialTheme.typography.titleLargeEmphasized.fontWeight,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = host.onClose, shapes = IconButtonDefaults.shapes()) {
                        Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp + host.bottomContentPadding),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val featured = featuredProviders.mapNotNull(registry::get)
            featured.forEachIndexed { index, page ->
                ProviderItem(page, index == 0, index == featured.lastIndex, openPage)
            }
            registry.rootGroups.forEach { group ->
                val pages = group.pages.filterNot { it in featuredProviders }.mapNotNull(registry::get)
                if (pages.isEmpty()) return@forEach
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
                )
                pages.forEachIndexed { index, page ->
                    IntegrationItem(
                        first = index == 0,
                        last = index == pages.lastIndex,
                        onClick = { openPage(page.id) },
                        title = page.title,
                        supporting = null,
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .background(
                                    MaterialTheme.colorScheme.secondaryContainer,
                                    MaterialShapes.Cookie9Sided.toPolygonShape(),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(page.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
            }
        }
    }
}

private val featuredProviders = listOf(SettingsPageId.YOUTUBE_MUSIC, SettingsPageId.SPOTIFY)

/** The providers that sync, with their connection state. */
@Composable
private fun ProviderItem(
    page: SettingsPageRegistration,
    first: Boolean,
    last: Boolean,
    openPage: (SettingsPageId) -> Unit,
) {
    val spotify = page.id == SettingsPageId.SPOTIFY
    val accent = if (spotify) SpotifyAccent else YouTubeMusicAccent
    val connected =
        if (spotify) Settings.shared.spotifySession.isNotBlank() else ProviderSync.youtubeAccountKey() != null
    val provider = if (spotify) SyncProvider.SPOTIFY else SyncProvider.YOUTUBE_MUSIC
    val synced = ProviderSync.links.count { it.provider == provider }
    val state = stringResource(if (connected) Res.string.provider_connected else Res.string.provider_connect)
    val count = if (synced > 0) " · " + stringResource(Res.string.provider_synced_count, synced) else ""
    IntegrationItem(
        first = first,
        last = last,
        onClick = { openPage(page.id) },
        title = page.title,
        supporting = state + count,
    ) {
        Box(
            Modifier.size(56.dp).background(accent, MaterialShapes.Cookie9Sided.toPolygonShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(page.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
        }
    }
}

/** One row of a segmented list, whose corners round out while it is pressed. */
@Composable
private fun IntegrationItem(
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    title: String,
    supporting: String?,
    leading: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = segmentedGroupShape(first, last, pressed, outer = 24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        interactionSource = interactionSource,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (supporting != null) {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
