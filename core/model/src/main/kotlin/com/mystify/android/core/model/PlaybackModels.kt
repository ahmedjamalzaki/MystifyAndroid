package com.mystify.android.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ShuffleMode {
    RANDOM,
    BALANCED,
    FRESH,
}

@Serializable
enum class RepeatMode {
    OFF,
    CONTEXT,
    TRACK,
}

@Serializable
enum class VolumeLevel(val targetLufs: Float) {
    QUIET(-23f),
    NORMAL(-14f),
    LOUD(-11f),
}

@Serializable
enum class AudioDeviceType {
    SPEAKER,
    WIRED_HEADSET,
    BLUETOOTH_A2DP,
    USB_AUDIO,
    OTHER,
}

/**
 * Matches the stable order and labels of Rust `EqEffect` in `crates/mystify-audio/src/eq.rs`.
 */
@Serializable
enum class EqEffect(val label: String) {
    NONE("None"),
    UNDERWATER("Underwater"),
    UNDERWATER_WAVE("Underwater Wave"),
    LO_FI("Lo-Fi"),
    TELEPHONE("Telephone"),
    ECHO("Echo"),
    CHORUS("Chorus"),
    REVERB("Reverb"),
}

@Serializable
data class EqConfig(
    val enabled: Boolean = false,
    val proMode: Boolean = false,
    val gainsDb: List<Float> = List(TOTAL_BANDS) { 0f },
    /** `null` enables automatic headroom calculation; `0f` leaves gain unchanged. */
    val preampDb: Float? = null,
    val effect: EqEffect = EqEffect.NONE,
) {
    fun sanitized(): EqConfig {
        val normalized = List(TOTAL_BANDS) { index ->
            val raw = gainsDb.getOrElse(index) { 0f }
            if (raw.isFinite()) raw.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB) else 0f
        }
        val safePreamp = preampDb?.takeIf { it.isFinite() }?.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB)
        return copy(gainsDb = normalized, preampDb = safePreamp)
    }

    /**
     * In Basic (6-band) mode, only `BASIC_BAND_INDICES` contribute to DSP output while
     * the hidden Pro bands remain preserved in `gainsDb`.
     */
    fun effectiveBandGains(): FloatArray {
        val clean = sanitized()
        val out = FloatArray(TOTAL_BANDS)
        if (!clean.enabled) return out
        if (clean.proMode) {
            for (i in 0 until TOTAL_BANDS) out[i] = clean.gainsDb[i]
        } else {
            for (i in BASIC_BAND_INDICES) out[i] = clean.gainsDb[i]
        }
        return out
    }

    companion object {
        const val TOTAL_BANDS = 12
        const val BASIC_BANDS = 6
        const val MAX_GAIN_DB = 6f
        const val MIN_PREAMP_DB = -18f
        const val MAX_PREAMP_DB = 6f

        val PRO_FREQUENCIES_HZ = floatArrayOf(
            30f, 60f, 95f, 150f, 250f, 400f, 630f, 1000f, 2400f, 4800f, 8000f, 15000f,
        )
        val BASIC_BAND_INDICES = intArrayOf(1, 3, 5, 7, 8, 11)
        val BASIC_FREQUENCIES_HZ = floatArrayOf(60f, 150f, 400f, 1000f, 2400f, 15000f)
    }
}
