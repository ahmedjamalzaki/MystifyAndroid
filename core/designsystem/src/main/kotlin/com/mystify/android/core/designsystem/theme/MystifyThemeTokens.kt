package com.mystify.android.core.designsystem.theme

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mystify.android.core.model.CustomColorPalette
import com.mystify.android.core.model.GlassQuality
import com.mystify.android.core.model.ThemePresetSpec
import com.mystify.android.core.model.ThemeScheduleMode
import com.mystify.android.core.model.ThemeSkin

@Immutable
data class MystifyColors(
    val bgTop: Color,
    val bgBottom: Color,
    val bgGlow: Color,
    val panel: Color,
    val raised: Color,
    val hover: Color,
    val popup: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val ink: Color,
    val accent: Color,
    val playBg: Color,
    val playContent: Color,
    val surfaceBorder: Color,
    val glassTint: Color,
)

@Immutable
data class MystifyShapes(
    val panelRadius: Dp,
    val cardRadius: Dp,
    val buttonRadius: Dp,
    val coverRadius: Dp,
)

@Immutable
data class MystifyGlassStyle(
    val blurRadius: Dp,
    val glassOpacity: Float,
    val quality: GlassQuality,
    val supportsNativeBlur: Boolean,
) {
    /** True when native `RenderEffect.createBlurEffect` is active (API 31+ and quality != LOW). */
    val useNativeBlur: Boolean
        get() = supportsNativeBlur && quality != GlassQuality.LOW && blurRadius > 0.dp

    /** Effective blur scaled down for MEDIUM quality to balance battery and smoothness. */
    val effectiveBlurRadius: Dp
        get() = when (quality) {
            GlassQuality.HIGH -> blurRadius
            GlassQuality.MEDIUM -> blurRadius * 0.55f
            GlassQuality.LOW -> 0.dp
        }
}

@Immutable
data class MystifyThemeState(
    val skin: ThemeSkin = ThemeSkin.LIQUID_GLASS,
    val presetId: String = "tokyo-night",
    val customPalette: CustomColorPalette = CustomColorPalette(),
    val glassQuality: GlassQuality = GlassQuality.HIGH,
    val blurRadiusDp: Float = 24f,
    val glassOpacity: Float = 0.16f,
    val panelRadiusDp: Float = 24f,
    val cardRadiusDp: Float = 18f,
    val buttonRadiusDp: Float = 14f,
    val coverRadiusDp: Float = 12f,
    val wallpaperUri: String? = null,
    val wallpaperDim: Float = 0.45f,
    val scheduleMode: ThemeScheduleMode = ThemeScheduleMode.MANUAL,
    val dayPresetId: String = "nord",
    val nightPresetId: String = "midnight",
    val dayStartHour: Int = 7,
    val dayEndHour: Int = 20,
)

/**
 * Resolves a [ThemePresetSpec] into skin-specific [MystifyColors], matching Mystify Rust's
 * `Preset::colors(skin)` in `crates/mystify/src/themes.rs`.
 */
fun resolveThemeColors(skin: ThemeSkin, spec: ThemePresetSpec): MystifyColors {
    val base = Color(spec.baseArgb.toInt())
    val panel = Color(spec.panelArgb.toInt())
    val raised = Color(spec.raisedArgb.toInt())
    val hover = Color(spec.hoverArgb.toInt())
    val text = Color(spec.textArgb.toInt())
    val muted = Color(spec.mutedArgb.toInt())
    val accent = Color(spec.accentArgb.toInt())
    val faint = lerp(muted, panel, 0.22f)

    return when (skin) {
        ThemeSkin.LIQUID_GLASS -> MystifyColors(
            bgTop = spec.bgTopArgb?.let { Color(it.toInt()) } ?: lerp(panel, raised, 0.55f),
            bgBottom = spec.bgBottomArgb?.let { Color(it.toInt()) } ?: base,
            bgGlow = spec.bgGlowArgb?.let { Color(it.toInt()) } ?: accent.copy(alpha = 0.24f),
            panel = Color.White.copy(alpha = 0.10f),
            raised = Color.White.copy(alpha = 0.16f),
            hover = Color.White.copy(alpha = 0.24f),
            popup = raised.copy(alpha = 0.90f),
            text = text,
            muted = muted,
            faint = faint,
            ink = base,
            accent = accent,
            playBg = accent,
            playContent = base,
            surfaceBorder = Color.White.copy(alpha = 0.22f),
            glassTint = lerp(Color.White, accent, 0.12f),
        )
        ThemeSkin.FLAT -> MystifyColors(
            bgTop = spec.bgTopArgb?.let { Color(it.toInt()) } ?: base,
            bgBottom = spec.bgBottomArgb?.let { Color(it.toInt()) } ?: base,
            bgGlow = Color.Transparent,
            panel = panel,
            raised = raised,
            hover = hover,
            popup = raised,
            text = text,
            muted = muted,
            faint = faint,
            ink = base,
            accent = accent,
            playBg = accent,
            playContent = base,
            surfaceBorder = Color.White.copy(alpha = 0.06f),
            glassTint = panel,
        )
    }
}

fun resolveGlassStyle(state: MystifyThemeState): MystifyGlassStyle = MystifyGlassStyle(
    blurRadius = state.blurRadiusDp.coerceIn(0f, 48f).dp,
    glassOpacity = state.glassOpacity.coerceIn(0.05f, 0.50f),
    quality = state.glassQuality,
    supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
)

fun resolveShapes(state: MystifyThemeState): MystifyShapes = MystifyShapes(
    panelRadius = state.panelRadiusDp.coerceIn(0f, 40f).dp,
    cardRadius = state.cardRadiusDp.coerceIn(0f, 30f).dp,
    buttonRadius = state.buttonRadiusDp.coerceIn(0f, 30f).dp,
    coverRadius = state.coverRadiusDp.coerceIn(0f, 40f).dp,
)
