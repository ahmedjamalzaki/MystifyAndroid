package com.mystify.android.core.audio.device

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.mystify.android.core.model.AudioDeviceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class AudioOutputDevice(
    val deviceId: String,
    val displayName: String,
    val type: AudioDeviceType,
)

/**
 * Monitors active audio output devices (Bluetooth, wired headset, USB DAC, phone speaker)
 * so each output automatically loads and saves its own [com.mystify.android.core.model.EqConfig],
 * volume, and normalization profile.
 */
@Singleton
class AudioOutputMonitor @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _activeDevice = MutableStateFlow(resolveCurrentOutput())
    val activeDevice: StateFlow<AudioOutputDevice> = _activeDevice.asStateFlow()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            _activeDevice.value = resolveCurrentOutput()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            _activeDevice.value = resolveCurrentOutput()
        }
    }

    private var started = false

    fun start() {
        if (started) return
        started = true
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        _activeDevice.value = resolveCurrentOutput()
    }

    fun stop() {
        if (!started) return
        started = false
        audioManager.unregisterAudioDeviceCallback(callback)
    }

    private fun resolveCurrentOutput(): AudioOutputDevice {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val preferred = outputs
            .sortedBy { priorityOf(it.type) }
            .firstOrNull { priorityOf(it.type) < Int.MAX_VALUE }

        if (preferred == null) {
            return AudioOutputDevice(
                deviceId = "builtin_speaker",
                displayName = "Phone Speaker",
                type = AudioDeviceType.SPEAKER,
            )
        }

        val mappedType = mapDeviceType(preferred.type)
        val productName = preferred.productName?.toString().orEmpty().ifBlank { defaultLabel(mappedType) }
        val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) preferred.address else ""
        val stableKey = "${mappedType.name}:${address.ifBlank { productName }}"
        return AudioOutputDevice(
            deviceId = stableKey,
            displayName = productName,
            type = mappedType,
        )
    }

    private fun priorityOf(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> 0
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        -> 1
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        -> 2
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 3
        else -> Int.MAX_VALUE
    }

    private fun mapDeviceType(type: Int): AudioDeviceType = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> AudioDeviceType.BLUETOOTH_A2DP
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        -> AudioDeviceType.WIRED_HEADSET
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        -> AudioDeviceType.USB_AUDIO
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioDeviceType.SPEAKER
        else -> AudioDeviceType.OTHER
    }

    private fun defaultLabel(type: AudioDeviceType): String = when (type) {
        AudioDeviceType.BLUETOOTH_A2DP -> "Bluetooth Audio"
        AudioDeviceType.WIRED_HEADSET -> "Wired Headphones"
        AudioDeviceType.USB_AUDIO -> "USB Audio"
        AudioDeviceType.SPEAKER -> "Phone Speaker"
        AudioDeviceType.OTHER -> "Audio Output"
    }
}
