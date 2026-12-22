package com.metrolist.shared.model

enum class MusicSearchSource {
    AUTO,
    YOUTUBE_MUSIC,
    SPOTIFY,
    SOUNDCLOUD,
}

val MusicSearchSource.catalogSource: MusicSearchSource
    get() = if (this == MusicSearchSource.AUTO) MusicSearchSource.SOUNDCLOUD else this
