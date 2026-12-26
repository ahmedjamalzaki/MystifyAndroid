package com.mystify.android.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.mystify.android.core.model.AudioDeviceType
import com.mystify.android.core.model.EqEffect
import com.mystify.android.core.model.VolumeLevel

/**
 * Per-output-device audio preferences (volume, mute restore level, normalization,
 * 6/12-band equalizer curve, preamp, and DSP effect).
 */
@Entity(tableName = "device_audio_profiles")
data class DeviceAudioProfileEntity(
    @PrimaryKey val deviceId: String,
    val deviceName: String,
    val deviceType: AudioDeviceType,
    val volume: Float = 1.0f,
    val lastUnmutedVolume: Float? = null,
    val normalizeEnabled: Boolean = true,
    val volumeLevel: VolumeLevel = VolumeLevel.NORMAL,
    val eqEnabled: Boolean = false,
    val eqProMode: Boolean = false,
    val eqGainsJson: String = "[0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0]",
    val eqPreampDb: Float? = null,
    val eqEffect: EqEffect = EqEffect.NONE,
    val eqPresetName: String? = null,
    val updatedAtMs: Long,
)
