package com.metrolist.shared.api

import meow.nyx.spotlib.TrackItem

internal actual val spotifyTrackSearch: (suspend (String, Int) -> List<TrackItem>)? = null
