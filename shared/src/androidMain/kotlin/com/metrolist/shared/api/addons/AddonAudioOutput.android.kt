package com.metrolist.shared.api.addons

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.metrolist.shared.youtube.playback.AndroidContextProvider

private val losslessRoutes =
    setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        AudioDeviceInfo.TYPE_HDMI_EARC,
    )

internal actual fun addonLosslessOutput(): Boolean {
    val audio = AndroidContextProvider.applicationContext.getSystemService(AudioManager::class.java) ?: return false
    if (Build.VERSION.SDK_INT < 33) return false
    val attributes =
        AudioAttributes
            .Builder()
            .setUsage(
                AudioAttributes.USAGE_MEDIA,
            ).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    return runCatching {
        val routed = audio.getAudioDevicesForAttributes(attributes)
        routed.isNotEmpty() && routed.all { it.type in losslessRoutes }
    }.getOrDefault(false)
}
