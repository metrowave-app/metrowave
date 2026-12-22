package com.metrolist.shared.discord

import com.metrolist.shared.model.SongItem

object DiscordActivityBuilder {
    fun build(
        song: SongItem,
        artistName: String,
        albumName: String?,
        artistThumbnail: String?,
        songTitle: String,
        startTimestamp: Long,
        endTimestamp: Long?,
        advancedMode: Boolean,
        activityType: Int = DiscordActivity.TYPE_LISTENING,
        activityName: String? = null,
        stateTemplate: String = DiscordDefaults.STATE_TEMPLATE,
        detailsTemplate: String = DiscordDefaults.DETAILS_TEMPLATE,
        unknownAlbum: String = "",
    ): DiscordActivity {
        val state: String
        val details: String?
        val artistId = song.artists.firstOrNull()?.id ?: ""
        val albumId = song.album?.id ?: ""

        if (advancedMode) {
            state =
                DiscordTemplateRenderer.render(
                    stateTemplate.ifEmpty { DiscordDefaults.STATE_TEMPLATE },
                    songTitle,
                    artistName,
                    albumName,
                    song.id,
                    artistId,
                    albumId,
                    unknownAlbum,
                )
            details =
                DiscordTemplateRenderer.render(
                    detailsTemplate.ifEmpty { DiscordDefaults.DETAILS_TEMPLATE },
                    songTitle,
                    artistName,
                    albumName,
                    song.id,
                    artistId,
                    albumId,
                    unknownAlbum,
                )
        } else {
            state = artistName
            details = songTitle
        }

        val renderedName =
            if (advancedMode && !activityName.isNullOrEmpty()) {
                DiscordTemplateRenderer.render(
                    activityName,
                    songTitle,
                    artistName,
                    albumName,
                    song.id,
                    artistId,
                    albumId,
                    unknownAlbum,
                )
            } else {
                activityName?.takeIf { it.isNotEmpty() } ?: songTitle
            }

        return DiscordActivity(
            activityType = activityType,
            name = renderedName,
            state = state,
            details = details,
            startTimestamp = startTimestamp,
            endTimestamp = endTimestamp,
            largeImage = song.thumbnail,
            largeText = albumName,
            smallImage = artistThumbnail,
            smallText = artistName,
            button1Label = DiscordDefaults.WEBSITE_LABEL,
            button1Url = DiscordDefaults.WEBSITE_URL,
            button2Label = null,
            button2Url = null,
        )
    }
}
