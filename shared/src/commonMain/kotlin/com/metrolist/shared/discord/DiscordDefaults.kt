package com.metrolist.shared.discord

object DiscordDefaults {
    const val YOUTUBE_WATCH_URL = "https://music.youtube.com/watch?v="

    const val WEBSITE_LABEL = "Visit MetroWave"
    const val WEBSITE_URL = "https://metrowave.enlvis.xyz"

    const val STATE_TEMPLATE = "{artist.name}"
    const val DETAILS_TEMPLATE = "{song.name}"

    const val DISCORD_OAUTH_AUTHORIZE = "https://discord.com/oauth2/authorize"
    const val DISCORD_OAUTH_TOKEN = "https://discord.com/api/v10/oauth2/token"
    const val DISCORD_REDIRECT_URI = "metrolist-auth://discord/callback"

    const val DISCORD_SCOPES = "openid sdk.social_layer_presence"
}
