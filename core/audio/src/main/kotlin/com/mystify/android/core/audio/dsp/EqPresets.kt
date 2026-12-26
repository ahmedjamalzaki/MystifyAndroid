package com.mystify.android.core.audio.dsp

import com.mystify.android.core.model.EqConfig

data class EqPreset(
    val name: String,
    val basicGains6: List<Float>,
)

/**
 * All 22 built-in equalizer presets ported verbatim from Mystify Rust
 * (`crates/mystify/src/model.rs`).
 */
object EqPresets {

    val ALL: List<EqPreset> = listOf(
        EqPreset("Flat", listOf(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f)),
        EqPreset("Acoustic", listOf(4.0f, 3.0f, 1.0f, 1.5f, 2.5f, 2.0f)),
        EqPreset("Bass Booster", listOf(5.0f, 4.0f, 3.0f, 1.0f, 0.0f, 0.0f)),
        EqPreset("Bass Reducer", listOf(-3.0f, -3.0f, -1.0f, 0.0f, 0.0f, 0.0f)),
        EqPreset("Classical", listOf(4.0f, 3.0f, 0.0f, 0.0f, 0.0f, 3.0f)),
        EqPreset("Dance", listOf(5.0f, 3.0f, 0.0f, 1.0f, 3.0f, 4.0f)),
        EqPreset("Deep", listOf(4.0f, 2.0f, 0.0f, 1.0f, 3.0f, 2.0f)),
        EqPreset("Electronic", listOf(4.0f, 2.0f, 0.0f, 0.0f, 3.0f, 5.0f)),
        EqPreset("Hip-Hop", listOf(5.0f, 3.0f, 0.0f, 1.0f, 2.0f, 1.0f)),
        EqPreset("Jazz", listOf(3.0f, 1.0f, 0.0f, 1.0f, 2.0f, 3.0f)),
        EqPreset("Latin", listOf(3.0f, 0.0f, 0.0f, 1.0f, 3.0f, 4.0f)),
        EqPreset("Loudness", listOf(5.0f, 3.0f, 0.0f, 0.0f, 3.0f, 4.0f)),
        EqPreset("Lounge", listOf(3.0f, 0.0f, 0.0f, 0.0f, 2.0f, 3.0f)),
        EqPreset("Piano", listOf(3.0f, 1.0f, 0.0f, 1.0f, 2.0f, 3.0f)),
        EqPreset("Pop", listOf(-1.0f, -1.0f, 2.0f, 3.0f, 2.0f, 0.0f)),
        EqPreset("R&B", listOf(4.0f, 2.0f, 0.0f, 1.0f, 2.0f, 1.0f)),
        EqPreset("Rock", listOf(4.0f, 2.0f, 0.0f, 1.0f, 3.0f, 4.0f)),
        EqPreset("Small Speakers", listOf(4.0f, 2.0f, 0.0f, -1.0f, -2.0f, -2.0f)),
        EqPreset("Spoken Word", listOf(-2.0f, -1.0f, 0.0f, 2.0f, 3.0f, 1.0f)),
        EqPreset("Treble Booster", listOf(0.0f, 0.0f, 0.0f, 1.0f, 3.0f, 5.0f)),
        EqPreset("Treble Reducer", listOf(0.0f, 0.0f, 0.0f, -2.0f, -3.0f, -3.0f)),
        EqPreset("Vocal Booster", listOf(-1.0f, -2.0f, 0.0f, 3.0f, 3.0f, 2.0f)),
    )

    val BAND_LABELS_12 = listOf("30", "60", "95", "150", "250", "400", "630", "1k", "2.4k", "4.8k", "8k", "15k")

    /**
     * Applies a 6-band preset onto the 12-band array, zeroing detail bands and keeping
     * the current `enabled`, `proMode`, and `effect` settings (matching Rust `Extras::preset`).
     */
    fun applyPreset(current: EqConfig, preset: EqPreset): EqConfig {
        val gains = MutableList(EqConfig.TOTAL_BANDS) { 0f }
        EqConfig.BASIC_BAND_INDICES.forEachIndexed { idx, bandIndex ->
            gains[bandIndex] = preset.basicGains6.getOrElse(idx) { 0f }
        }
        return current.copy(gainsDb = gains, preampDb = null).sanitized()
    }
}
