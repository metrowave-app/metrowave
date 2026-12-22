package com.metrolist.android.playback

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

internal fun withoutPlatformOpus(delegate: MediaCodecSelector = MediaCodecSelector.DEFAULT): MediaCodecSelector =
    MediaCodecSelector { mimeType, secure, tunneling ->
        if (mimeType.equals(MimeTypes.AUDIO_OPUS, ignoreCase = true)) {
            emptyList()
        } else {
            delegate.getDecoderInfos(mimeType, secure, tunneling)
        }
    }
