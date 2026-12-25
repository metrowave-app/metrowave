package com.metrolist.shared.recognition

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

internal const val RECOGNITION_SAMPLE_RATE = 16_000

internal suspend fun requestMicrophoneAccess(): Boolean =
    suspendCancellableCoroutine { continuation ->
        AVAudioSession.sharedInstance().requestRecordPermission { granted ->
            if (continuation.isActive) continuation.resume(granted)
        }
    }

/** Records 16-bit little-endian mono PCM at [RECOGNITION_SAMPLE_RATE], or returns null without a microphone. */
@OptIn(ExperimentalForeignApi::class)
internal suspend fun recordRecognitionSample(): ByteArray? {
    val path = NSTemporaryDirectory() + "recognition.wav"
    val session = AVAudioSession.sharedInstance()
    var recorder: AVAudioRecorder? = null
    try {
        session.setCategory(
            AVAudioSessionCategoryPlayAndRecord,
            withOptions = AVAudioSessionCategoryOptionDefaultToSpeaker,
            error = null,
        )
        session.setActive(true, error = null)
        val active =
            AVAudioRecorder(
                uRL = NSURL.fileURLWithPath(path),
                settings =
                    mapOf<Any?, Any>(
                        // Int rather than UInt, so it reaches AVFoundation as an NSNumber.
                        "AVFormatIDKey" to kAudioFormatLinearPCM.toInt(),
                        "AVSampleRateKey" to RECOGNITION_SAMPLE_RATE.toDouble(),
                        "AVNumberOfChannelsKey" to 1,
                        "AVLinearPCMBitDepthKey" to 16,
                        "AVLinearPCMIsFloatKey" to false,
                        "AVLinearPCMIsBigEndianKey" to false,
                    ),
                error = null,
            )
        recorder = active
        if (!active.record()) return null
        delay(12.seconds)
        active.stop()
        val data = NSData.dataWithContentsOfFile(path) ?: return null
        val length = data.length.toInt()
        if (length == 0) return null
        return wavSamples(checkNotNull(data.bytes).reinterpret<ByteVar>().readBytes(length))
    } finally {
        recorder?.stop()
        recorder?.deleteRecording()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
    }
}

/** Finds the `data` chunk; iOS puts padding chunks before it. */
private fun wavSamples(file: ByteArray): ByteArray? {
    var offset = 12
    while (offset + 8 <= file.size) {
        var size = 0
        repeat(4) { size = size or ((file[offset + 4 + it].toInt() and 0xff) shl (it * 8)) }
        if (size < 0) return null
        val start = offset + 8
        if (file.decodeToString(offset, offset + 4) == "data") {
            val length = minOf(size, file.size - start) and 1.inv()
            return if (length > 0) file.copyOfRange(start, start + length) else null
        }
        offset = start + size + (size and 1)
    }
    return null
}
