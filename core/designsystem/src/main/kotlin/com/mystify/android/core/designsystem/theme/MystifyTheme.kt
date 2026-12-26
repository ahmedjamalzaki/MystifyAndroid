package com.mystify.android.core.designsystem.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.mystify.android.core.model.ThemePresetSpec
import com.mystify.android.core.model.ThemeSkin
import java.util.Calendar

private val DefaultSpec = BuiltInThemes.find("tokyo-night") ?: BuiltInThemes.DEFAULT_FLAT

val LocalMystifyColors = staticCompositionLocalOf {
    resolveThemeColors(ThemeSkin.LIQUID_GLASS, DefaultSpec)
}
val LocalMystifyShapes = staticCompositionLocalOf {
    resolveShapes(MystifyThemeState())
}
val LocalMystifyGlass = staticCompositionLocalOf {
    resolveGlassStyle(MystifyThemeState())
}
val LocalMystifySkin = staticCompositionLocalOf {
    ThemeSkin.LIQUID_GLASS
}

object MystifyTheme {
    val colors: MystifyColors
        @Composable @ReadOnlyComposable get() = LocalMystifyColors.current

    val shapes: MystifyShapes
        @Composable @ReadOnlyComposable get() = LocalMystifyShapes.current

    val glass: MystifyGlassStyle
        @Composable @ReadOnlyComposable get() = LocalMystifyGlass.current

    val skin: ThemeSkin
        @Composable @ReadOnlyComposable get() = LocalMystifySkin.current
}

/**
 * Dynamically applies either [ThemeSkin.LIQUID_GLASS] or [ThemeSkin.FLAT] with smooth
 * color transitions and bridges into Material 3's color scheme and shapes.
 */
@Composable
fun MystifyTheme(
    state: MystifyThemeState,
    customPresetOverride: ThemePresetSpec? = null,
    currentHour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    isSystemDark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val effectiveId = BuiltInThemes.resolveEffectivePresetId(
        selectedId = state.presetId,
        scheduleMode = state.scheduleMode,
        dayPresetId = state.dayPresetId,
        nightPresetId = state.nightPresetId,
        dayStartHour = state.dayStartHour,
        dayEndHour = state.dayEndHour,
        currentHour = currentHour,
        isSystemDark = isSystemDark,
    )

    val presetSpec = customPresetOverride ?: when (effectiveId) {
        "custom" -> BuiltInThemes.buildCustomPreset(state.customPalette)
        else -> BuiltInThemes.find(effectiveId) ?: DefaultSpec
    }

    val target = resolveThemeColors(state.skin, presetSpec)
    val anim = tween<androidx.compose.ui.graphics.Color>(durationMillis = 280)

    val animatedColors = MystifyColors(
        bgTop = animateColorAsState(target.bgTop, anim, label = "bgTop").value,
        bgBottom = animateColorAsState(target.bgBottom, anim, label = "bgBottom").value,
        bgGlow = animateColorAsState(target.bgGlow, anim, label = "bgGlow").value,
        panel = animateColorAsState(target.panel, anim, label = "panel").value,
        raised = animateColorAsState(target.raised, anim, label = "raised").value,
        hover = animateColorAsState(target.hover, anim, label = "hover").value,
        popup = animateColorAsState(target.popup, anim, label = "popup").value,
        text = animateColorAsState(target.text, anim, label = "text").value,
        muted = animateColorAsState(target.muted, anim, label = "muted").value,
        faint = animateColorAsState(target.faint, anim, label = "faint").value,
        ink = animateColorAsState(target.ink, anim, label = "ink").value,
        accent = animateColorAsState(target.accent, anim, label = "accent").value,
        playBg = animateColorAsState(target.playBg, anim, label = "playBg").value,
        playContent = animateColorAsState(target.playContent, anim, label = "playContent").value,
        surfaceBorder = animateColorAsState(target.surfaceBorder, anim, label = "surfaceBorder").value,
        glassTint = animateColorAsState(target.glassTint, anim, label = "glassTint").value,
    )

    val shapes = resolveShapes(state)
    val glass = resolveGlassStyle(state)

    val materialScheme = darkColorScheme(
        primary = animatedColors.accent,
        onPrimary = animatedColors.ink,
        secondary = animatedColors.muted,
        onSecondary = animatedColors.ink,
        background = animatedColors.bgBottom,
        onBackground = animatedColors.text,
        surface = animatedColors.panel,
        onSurface = animatedColors.text,
        surfaceVariant = animatedColors.raised,
        onSurfaceVariant = animatedColors.muted,
        outline = animatedColors.surfaceBorder,
    )

    val materialShapes = Shapes(
        small = RoundedCornerShape(shapes.coverRadius),
        medium = RoundedCornerShape(shapes.buttonRadius),
        large = RoundedCornerShape(shapes.cardRadius),
        extraLarge = RoundedCornerShape(shapes.panelRadius),
    )

    CompositionLocalProvider(
        LocalMystifyColors provides animatedColors,
        LocalMystifyShapes provides shapes,
        LocalMystifyGlass provides glass,
        LocalMystifySkin provides state.skin,
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            shapes = materialShapes,
            content = content,
        )
    }
}
