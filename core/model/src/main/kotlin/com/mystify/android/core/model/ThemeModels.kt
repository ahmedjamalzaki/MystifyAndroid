package com.mystify.android.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeSkin {
    LIQUID_GLASS,
    FLAT,
}

@Serializable
enum class GlassQuality {
    LOW,
    MEDIUM,
    HIGH,
}

@Serializable
enum class ThemeScheduleMode {
    MANUAL,
    SCHEDULE,
    SYSTEM,
}

@Serializable
data class CustomColorPalette(
    val topArgb: Long = 0xFF493568,
    val bottomArgb: Long = 0xFF100F27,
    val accentArgb: Long = 0xFFF39ACF,
)

@Serializable
data class ThemePresetSpec(
    val id: String,
    val name: String,
    val baseArgb: Long,
    val panelArgb: Long,
    val raisedArgb: Long,
    val hoverArgb: Long,
    val textArgb: Long,
    val mutedArgb: Long,
    val accentArgb: Long,
    val bgTopArgb: Long? = null,
    val bgBottomArgb: Long? = null,
    val bgGlowArgb: Long? = null,
    val panelRadiusDp: Float = 24f,
    val cardRadiusDp: Float = 18f,
    val buttonRadiusDp: Float = 14f,
    val coverRadiusDp: Float = 12f,
    val blurRadiusDp: Float = 24f,
    val glassOpacity: Float = 0.16f,
    val wallpaperUri: String? = null,
    val wallpaperDim: Float = 0.45f,
    val preferredSkin: ThemeSkin? = null,
    val isBuiltIn: Boolean = true,
)
