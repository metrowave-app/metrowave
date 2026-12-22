package com.metrolist.android.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioFileExportFormatTest {
    @Test
    fun suggestsTheContainerProducedByTheAudioExporter() {
        assertEquals(AudioFileExportFormat.OPUS, AudioFileExportFormat.fromStoredMimeType("audio/webm; codecs=opus"))
        assertEquals(AudioFileExportFormat.M4A, AudioFileExportFormat.fromStoredMimeType("Audio/AAC"))
        assertEquals(AudioFileExportFormat.MP3, AudioFileExportFormat.fromStoredMimeType("audio/mpeg"))
        assertEquals(AudioFileExportFormat.OGG, AudioFileExportFormat.fromStoredMimeType("audio/ogg"))
    }

    @Test
    fun unknownTypesAreNotWrittenWithAnAudioExtension() {
        assertNull(AudioFileExportFormat.fromStoredMimeType(null))
        assertNull(AudioFileExportFormat.fromStoredMimeType("application/vnd.apple.mpegurl"))
    }
}
