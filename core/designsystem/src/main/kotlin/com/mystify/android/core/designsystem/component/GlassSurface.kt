package com.mystify.android.core.designsystem.component

import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.core.model.ThemeSkin

/**
 * Full-screen adaptive backdrop:
 * - In [ThemeSkin.LIQUID_GLASS]: renders the theme gradient plus ambient artwork/accent glow orbs.
 *   On Android 12+ (API 31+) with Medium/High glass quality, applies native `RenderEffect` blur
 *   *only to the dedicated background layer* so foreground text and controls stay razor-sharp.
 *   On older devices (API < 31) or LOW quality, seamlessly falls back to smooth radial gradients.
 * - In [ThemeSkin.FLAT]: renders a clean, lightweight solid/flat surface with zero blur overhead.
 */
@Composable
fun MystifyBackdrop(
    modifier: Modifier = Modifier,
    artworkGlowColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MystifyTheme.colors
    val glass = MystifyTheme.glass
    val skin = MystifyTheme.skin
    val density = LocalDensity.current
    val glowColor = artworkGlowColor?.copy(alpha = 0.34f) ?: colors.bgGlow

    Box(modifier = modifier.fillMaxSize()) {
        // Dedicated background layer (safe to apply RenderEffect without blurring children).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(colors.bgTop, colors.bgBottom),
                    ),
                ),
        )

        if (skin == ThemeSkin.LIQUID_GLASS && glowColor.alpha > 0.01f) {
            val blurPx = with(density) { (glass.effectiveBlurRadius * 1.8f).toPx() }
            val orbModifier = Modifier
                .fillMaxSize()
                .let { base ->
                    if (glass.useNativeBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 1f) {
                        base.graphicsLayer {
                            renderEffect = PlatformRenderEffect
                                .createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        }
                    } else {
                        base
                    }
                }
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = Offset(size.width * 0.22f, size.height * 0.14f),
                            radius = size.maxDimension * 0.56f,
                        ),
                        center = Offset(size.width * 0.22f, size.height * 0.14f),
                        radius = size.maxDimension * 0.56f,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.20f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.72f),
                            radius = size.maxDimension * 0.52f,
                        ),
                        center = Offset(size.width * 0.85f, size.height * 0.72f),
                        radius = size.maxDimension * 0.52f,
                    )
                }
            Box(modifier = orbModifier)
        }

        // Sharp foreground layer.
        Box(modifier = Modifier.fillMaxSize(), content = content)
    }
}

/**
 * Core container adapting automatically between frosted **Liquid Glass** panels and crisp **Flat** cards.
 */
@Composable
fun MystifySurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(MystifyTheme.shapes.cardRadius),
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MystifyTheme.colors
    val glass = MystifyTheme.glass
    val skin = MystifyTheme.skin

    val backgroundModifier = when (skin) {
        ThemeSkin.LIQUID_GLASS -> {
            val baseAlpha = glass.glassOpacity + if (elevated) 0.08f else 0f
            val topAlpha = (baseAlpha + 0.08f).coerceAtMost(0.55f)
            val bottomAlpha = (baseAlpha * 0.72f).coerceAtLeast(0.05f)
            val glassBrush = Brush.verticalGradient(
                colors = listOf(
                    colors.glassTint.copy(alpha = topAlpha),
                    colors.glassTint.copy(alpha = bottomAlpha),
                ),
            )
            // Top-lit specular highlight simulating curved glass edge refraction from rust-glass.
            val borderBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (elevated) 0.34f else 0.24f),
                    Color.White.copy(alpha = 0.07f),
                ),
            )
            Modifier
                .clip(shape)
                .background(glassBrush)
                .border(BorderStroke(borderWidth, borderBrush), shape)
        }
        ThemeSkin.FLAT -> {
            val fill = if (elevated) colors.raised else colors.panel
            Modifier
                .clip(shape)
                .background(fill)
                .border(BorderStroke(borderWidth, colors.surfaceBorder), shape)
        }
    }

    Box(
        modifier = modifier.then(backgroundModifier),
        content = content,
    )
}

/**
 * Adaptive action button respecting both skins and the user's custom button corner radius.
 */
@Composable
fun MystifyPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    val skin = MystifyTheme.skin
    val shape = RoundedCornerShape(shapes.buttonRadius)

    val containerColor = when {
        selected && skin == ThemeSkin.LIQUID_GLASS -> colors.accent.copy(alpha = 0.90f)
        selected -> colors.accent
        skin == ThemeSkin.LIQUID_GLASS -> Color.White.copy(alpha = 0.14f)
        else -> colors.raised
    }
    val borderColor = when {
        selected -> colors.accent.copy(alpha = 0.45f)
        skin == ThemeSkin.LIQUID_GLASS -> Color.White.copy(alpha = 0.20f)
        else -> colors.surfaceBorder
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(BorderStroke(1.dp, borderColor), shape)
            .clickable(onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
