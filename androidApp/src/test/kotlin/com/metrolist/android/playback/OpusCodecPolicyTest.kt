package com.metrolist.android.playback

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpusCodecPolicyTest {
    @Test
    fun neverAsksPlatformToDecodeOpus() {
        val selector = withoutPlatformOpus(MediaCodecSelector { _, _, _ -> error("Platform Opus lookup") })

        assertTrue(selector.getDecoderInfos(MimeTypes.AUDIO_OPUS, false, false).isEmpty())
        assertTrue(selector.getDecoderInfos("audio/OPUS", true, true).isEmpty())
    }

    @Test
    fun forwardsOtherFormatsAndDecoderRequirementsUnchanged() {
        val calls = mutableListOf<Triple<String, Boolean, Boolean>>()
        val selector =
            withoutPlatformOpus(
                MediaCodecSelector { mime, secure, tunneling ->
                    calls += Triple(mime, secure, tunneling)
                    emptyList()
                },
            )

        selector.getDecoderInfos(MimeTypes.AUDIO_AAC, false, true)
        selector.getDecoderInfos(MimeTypes.VIDEO_H264, true, false)
        assertEquals(
            listOf(Triple(MimeTypes.AUDIO_AAC, false, true), Triple(MimeTypes.VIDEO_H264, true, false)),
            calls,
        )
    }
}
