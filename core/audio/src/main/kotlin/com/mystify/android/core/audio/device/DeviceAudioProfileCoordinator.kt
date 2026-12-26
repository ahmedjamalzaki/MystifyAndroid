package com.mystify.android.core.audio.device

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.mystify.android.core.audio.dsp.MystifyAudioProcessor
import com.mystify.android.core.domain.repository.DeviceAudioProfileRepository
import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.EqConfig
import com.mystify.android.core.model.VolumeLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

/**
 * Coordinates [AudioOutputMonitor], [DeviceAudioProfileRepository], and [MystifyAudioProcessor]:
 * automatically saves the outgoing output device's volume, normalization, and 6/12-band EQ
 * profile and restores the newly connected device's profile.
 */
@OptIn(UnstableApi::class)
@Singleton
class DeviceAudioProfileCoordinator @Inject constructor(
    private val outputMonitor: AudioOutputMonitor,
    private val profileRepository: DeviceAudioProfileRepository,
    private val audioProcessor: MystifyAudioProcessor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    private val initialDevice = outputMonitor.activeDevice.value
    private val _currentProfile = MutableStateFlow(
        DeviceAudioProfile(
            deviceId = initialDevice.deviceId,
            deviceName = initialDevice.displayName,
            deviceType = initialDevice.type,
        ),
    )
    val currentProfile: StateFlow<DeviceAudioProfile> = _currentProfile.asStateFlow()

    private val _targetVolume = MutableStateFlow(_currentProfile.value.volume)
    val targetVolume: StateFlow<Float> = _targetVolume.asStateFlow()

    private var currentTrackLufs: Float? = null
    private var currentTrackPeak: Float = 1f

    fun start() {
        if (monitorJob != null) return
        outputMonitor.start()
        monitorJob = scope.launch {
            // Load initial device profile from Room.
            val initial = outputMonitor.activeDevice.value
            loadAndActivateDevice(initial, persistPrevious = false)

            outputMonitor.activeDevice
                .distinctUntilChanged()
                .collect { device ->
                    if (device.deviceId != _currentProfile.value.deviceId) {
                        loadAndActivateDevice(device, persistPrevious = true)
                    }
                }
        }
    }

    fun stop() {
        val snapshot = _currentProfile.value
        scope.launch { profileRepository.saveProfile(snapshot) }
        monitorJob?.cancel()
        monitorJob = null
        outputMonitor.stop()
    }

    fun setCurrentTrackLoudness(lufs: Float?, peak: Float = 1f) {
        currentTrackLufs = lufs
        currentTrackPeak = if (peak.isFinite() && peak > 0.0001f) peak else 1f
        applyNormalizationToProcessor(_currentProfile.value)
    }

    fun updateEqConfig(eqConfig: EqConfig) {
        val clean = eqConfig.sanitized()
        val updated = _currentProfile.value.copy(
            eqConfig = clean,
            updatedAtMs = System.currentTimeMillis(),
        )
        _currentProfile.value = updated
        audioProcessor.configureEq(clean)
        persistProfile(updated)
    }

    fun updateEqPresetName(presetName: String?) {
        val updated = _currentProfile.value.copy(
            eqPresetName = presetName,
            updatedAtMs = System.currentTimeMillis(),
        )
        _currentProfile.value = updated
        persistProfile(updated)
    }

    fun updateVolume(volume: Float) {
        val safeVolume = if (volume.isFinite()) volume.coerceIn(0f, 1.5f) else 1f
        val prev = _currentProfile.value
        val updated = prev.copy(
            volume = safeVolume,
            lastUnmutedVolume = if (safeVolume > 0f) safeVolume else prev.lastUnmutedVolume,
            updatedAtMs = System.currentTimeMillis(),
        )
        _currentProfile.value = updated
        _targetVolume.value = safeVolume
        persistProfile(updated)
    }

    fun toggleMute(): Float {
        val prev = _currentProfile.value
        val newVolume = if (prev.volume > 0f) {
            0f
        } else {
            prev.lastUnmutedVolume?.takeIf { it > 0f } ?: 0.7f
        }
        val updated = prev.copy(
            volume = newVolume,
            lastUnmutedVolume = if (prev.volume > 0f) prev.volume else prev.lastUnmutedVolume,
            updatedAtMs = System.currentTimeMillis(),
        )
        _currentProfile.value = updated
        _targetVolume.value = newVolume
        persistProfile(updated)
        return newVolume
    }

    fun updateNormalization(enabled: Boolean, volumeLevel: VolumeLevel) {
        val updated = _currentProfile.value.copy(
            normalizeEnabled = enabled,
            volumeLevel = volumeLevel,
            updatedAtMs = System.currentTimeMillis(),
        )
        _currentProfile.value = updated
        applyNormalizationToProcessor(updated)
        persistProfile(updated)
    }

    private suspend fun loadAndActivateDevice(
        device: AudioOutputDevice,
        persistPrevious: Boolean,
    ) {
        val previous = _currentProfile.value
        if (persistPrevious) {
            profileRepository.saveProfile(
                previous.copy(updatedAtMs = System.currentTimeMillis()),
            )
        }
        val saved = profileRepository.getProfile(device.deviceId)
        // Mirror Rust `Extras::activate_output`: if unseen, preserve current audio settings.
        val next = saved?.copy(
            deviceName = device.displayName,
            deviceType = device.type,
        ) ?: previous.copy(
            deviceId = device.deviceId,
            deviceName = device.displayName,
            deviceType = device.type,
            updatedAtMs = System.currentTimeMillis(),
        )

        _currentProfile.value = next
        _targetVolume.value = next.volume
        audioProcessor.configureEq(next.eqConfig)
        applyNormalizationToProcessor(next)

        if (saved == null) {
            profileRepository.saveProfile(next)
        }
    }

    private fun applyNormalizationToProcessor(profile: DeviceAudioProfile) {
        val gain = computeNormalizationGain(
            enabled = profile.normalizeEnabled,
            level = profile.volumeLevel,
            trackLufs = currentTrackLufs,
            trackPeak = currentTrackPeak,
        )
        audioProcessor.setNormalizationGain(gain)
    }

    private fun persistProfile(profile: DeviceAudioProfile) {
        scope.launch { profileRepository.saveProfile(profile) }
    }

    companion object {
        private const val UNKNOWN_LUFS = -9f
        private const val PEAK_CEILING = 0.966f
        private const val VOLUME_RANGE_DB = 50f

        /**
         * Matches Rust `loudness::gain`: clamps correction to [-24, +12] dB and enforces
         * peak ceiling `0.966` so normalization never clips dynamic or older masters.
         */
        fun computeNormalizationGain(
            enabled: Boolean,
            level: VolumeLevel,
            trackLufs: Float?,
            trackPeak: Float = 1f,
        ): Float {
            if (!enabled) return 1f
            val measuredLufs = trackLufs?.takeIf { it.isFinite() } ?: UNKNOWN_LUFS
            val safePeak = if (trackPeak.isFinite() && trackPeak > 0.0001f) trackPeak else 1f
            val deltaDb = (level.targetLufs - measuredLufs).coerceIn(-24f, 12f)
            val gain = 10f.pow(deltaDb / 20f)
            return gain.coerceAtMost(PEAK_CEILING / safePeak)
        }

        /**
         * Matches Rust `eq::perceptual_volume`: 50 dB logarithmic taper with smooth
         * fade-to-silence over the bottom 10% of the slider.
         */
        fun perceptualVolume(sliderValue: Float): Float {
            val v = sliderValue.coerceAtLeast(0f)
            if (v >= 1f) return v.coerceAtMost(1.5f)
            return 10f.pow((v - 1f) * VOLUME_RANGE_DB / 20f) * (v * 10f).coerceAtMost(1f)
        }
    }
}
