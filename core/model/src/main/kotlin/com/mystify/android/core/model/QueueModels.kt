package com.mystify.android.core.model

import kotlinx.serialization.Serializable

/**
 * Identifies which tier of the three-layer queue an upcoming item belongs to.
 */
sealed interface UpcomingSource {
    data class UserQueue(val index: Int) : UpcomingSource
    data class Context(val index: Int) : UpcomingSource
    data class Autoplay(val index: Int) : UpcomingSource
}

data class UpcomingItem(
    val source: UpcomingSource,
    val track: Track,
)

/**
 * Full resumable playback session snapshot, mirroring Mystify Rust `Session`
 * (`crates/mystify-player/src/listening.rs`).
 */
@Serializable
data class SavedSessionSnapshot(
    val id: Long = 0L,
    val accountKey: String = "",
    val label: String,
    val contextUri: String,
    val currentTrack: Track,
    val positionMs: Long,
    val contextTracks: List<Track>,
    val contextIndex: Int,
    val shuffleEnabled: Boolean,
    val shuffleOrder: List<Int>,
    val repeatMode: RepeatMode,
    val autoAdvance: Boolean,
    val isManualQueue: Boolean,
    val upNext: List<Track>,
    val autoplayTracks: List<Track>,
    val autoplayNext: Int,
    val autoplayCurrent: Int? = null,
    val updatedAtMs: Long = 0L,
) {
    /**
     * Exact port of Rust `Session::valid()`.
     */
    fun isValid(): Boolean {
        val count = contextTracks.size
        if (count == 0 || contextIndex !in 0 until count) return false
        if (autoplayNext !in 0..autoplayTracks.size) return false
        if (autoplayCurrent != null && autoplayCurrent !in autoplayTracks.indices) return false
        if (shuffleEnabled) {
            if (shuffleOrder.size != count) return false
            if (shuffleOrder.any { it !in 0 until count }) return false
            if (shuffleOrder.toSet().size != count) return false
        }
        return true
    }
}

/**
 * Domain model for a temporarily snoozed track (1, 7, or 30 days).
 */
data class SnoozedTrack(
    val accountKey: String,
    val trackUri: String,
    val trackTitle: String,
    val artistNames: String,
    val snoozedAtMs: Long,
    val expiresAtMs: Long,
)

/**
 * Domain model for per-output-device audio preferences.
 */
data class DeviceAudioProfile(
    val deviceId: String,
    val deviceName: String,
    val deviceType: AudioDeviceType,
    val volume: Float = 1.0f,
    val lastUnmutedVolume: Float? = null,
    val normalizeEnabled: Boolean = true,
    val volumeLevel: VolumeLevel = VolumeLevel.NORMAL,
    val eqConfig: EqConfig = EqConfig(),
    val eqPresetName: String? = null,
    val updatedAtMs: Long = 0L,
)
