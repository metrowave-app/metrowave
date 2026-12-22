/*
 * Metrolist Project (C) 2026
 * IntegrationCard layout adapted from JustNotesa/Meld.
 * SPDX-License-Identifier: GPL-3.0-only
 * https://github.com/JustNotesa/Meld
 */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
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
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IntegrationsHome(
    registry: SettingsUiRegistry,
    host: SharedIntegrationsHost,
    openPage: (SettingsPageId) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.integrations)) },
                navigationIcon = {
                    IconButton(onClick = host.onClose) {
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
        ) {
            ProviderTiles(registry, openPage)
            registry.rootGroups.forEach { group ->
                val pages = group.pages.filterNot { it in featuredProviders }.mapNotNull(registry::get)
                if (pages.isEmpty()) return@forEach
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    pages.forEachIndexed { index, page ->
                        val shape =
                            when {
                                pages.size == 1 -> {
                                    RoundedCornerShape(24.dp)
                                }

                                index == 0 -> {
                                    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
                                }

                                index == pages.lastIndex -> {
                                    RoundedCornerShape(
                                        topStart = 6.dp,
                                        topEnd = 6.dp,
                                        bottomStart = 24.dp,
                                        bottomEnd = 24.dp,
                                    )
                                }

                                else -> {
                                    RoundedCornerShape(6.dp)
                                }
                            }
                        Card(
                            onClick = { openPage(page.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = shape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(40.dp)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(page.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                                Text(page.title, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val featuredProviders = setOf(SettingsPageId.SPOTIFY, SettingsPageId.SOUNDCLOUD)

/** Large tiles for the two providers that sync, showing their connection state at a glance. */
@Composable
private fun ProviderTiles(
    registry: SettingsUiRegistry,
    openPage: (SettingsPageId) -> Unit,
) {
    val pages = featuredProviders.mapNotNull(registry::get)
    if (pages.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        pages.forEach { page ->
            val spotify = page.id == SettingsPageId.SPOTIFY
            val accent = if (spotify) SpotifyAccent else SoundCloudAccent
            val connected =
                if (spotify) Settings.shared.spotifySession.isNotBlank() else Settings.shared.soundCloudSession.isNotBlank()
            val provider = if (spotify) SyncProvider.SPOTIFY else SyncProvider.SOUNDCLOUD
            val synced = ProviderSync.links.count { it.provider == provider }
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 148.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(providerBrush(accent))
                    .clickable(role = Role.Button) { openPage(page.id) }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                    Icon(page.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Text(page.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(if (connected) Res.string.provider_connected else Res.string.provider_connect),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (connected && synced > 0) {
                    Text(stringResource(Res.string.provider_synced_count, synced), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
