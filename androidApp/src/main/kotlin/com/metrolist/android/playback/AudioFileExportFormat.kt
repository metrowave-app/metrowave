package com.metrolist.android.playback

internal enum class AudioFileExportFormat(
    val mimeType: String,
    val extension: String,
) {
    M4A("audio/mp4", "m4a"),
    MP3("audio/mpeg", "mp3"),
    OPUS("audio/ogg", "opus"),
    OGG("audio/ogg", "ogg"),
    FLAC("audio/flac", "flac"),
    WAV("audio/wav", "wav"),
    AIFF("audio/aiff", "aiff"),
    ;

    companion object {
        fun fromFileExtension(extension: String): AudioFileExportFormat? =
            entries.firstOrNull { it.extension.equals(extension, ignoreCase = true) }

        fun fromStoredMimeType(mimeType: String?): AudioFileExportFormat? =
            when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
                "audio/mp4", "audio/x-m4a", "audio/aac", "audio/mp4a-latm" -> M4A
                "audio/mpeg", "audio/mp3" -> MP3
                "audio/webm", "audio/opus" -> OPUS
                "audio/ogg" -> OGG
                "audio/flac", "audio/x-flac" -> FLAC
                "audio/wav", "audio/x-wav", "audio/wave" -> WAV
                "audio/aiff", "audio/x-aiff" -> AIFF
                else -> null
            }
    }
}
