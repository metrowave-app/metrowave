package com.metrolist.shared.model

enum class MusicSearchSource {
    AUTO,
    YOUTUBE_MUSIC,
    SPOTIFY,
    SOUNDCLOUD,
}

fun MusicSearchSource.includes(provider: MusicSearchSource): Boolean = this == MusicSearchSource.AUTO || this == provider
