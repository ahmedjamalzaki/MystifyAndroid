package com.mystify.android.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.mystify.android.core.model.CustomColorPalette
import com.mystify.android.core.model.ThemePresetSpec
import com.mystify.android.core.model.ThemeScheduleMode
import kotlin.math.max
import kotlin.math.min

/**
 * All 15 built-in theme presets ported verbatim from Mystify Rust
 * (`crates/mystify/src/themes.rs`).
 */
object BuiltInThemes {

    val PRESETS: List<ThemePresetSpec> = listOf(
        preset("catppuccin", "Catppuccin Mocha", 0xFF11111B, 0xFF1E1E2E, 0xFF313244, 0xFF45475A, 0xFFCDD6F4, 0xFFB4BBD6, 0xFFCBA6F7),
        preset("dracula", "Dracula", 0xFF191A21, 0xFF282A36, 0xFF363948, 0xFF44475A, 0xFFF8F8F2, 0xFFB9BFDA, 0xFFBD93F9),
        preset("nord", "Nord", 0xFF242933, 0xFF2E3440, 0xFF3B4252, 0xFF434C5E, 0xFFECEFF4, 0xFFC3CBD9, 0xFF88C0D0),
        preset("gruvbox", "Gruvbox", 0xFF1D2021, 0xFF282828, 0xFF3C3836, 0xFF504945, 0xFFEBDBB2, 0xFFC9BAA0, 0xFFFABD2F),
        preset("tokyo-night", "Tokyo Night", 0xFF13131A, 0xFF1A1B26, 0xFF292E42, 0xFF3B4261, 0xFFC0CAF5, 0xFFA9B1D6, 0xFF7AA2F7),
        preset("rose-pine", "Rosé Pine", 0xFF13111C, 0xFF1F1D2E, 0xFF2A2740, 0xFF403D52, 0xFFE0DEF4, 0xFFAAA6C3, 0xFFEBBCBA),
        preset("everforest", "Everforest", 0xFF1E2326, 0xFF2D353B, 0xFF36403F, 0xFF434E53, 0xFFE0D5BA, 0xFFB5BFB0, 0xFFA7C080),
        preset("solarized", "Solarized Dark", 0xFF00212B, 0xFF002B36, 0xFF073642, 0xFF11485A, 0xFFEEE8D5, 0xFFA3B1B1, 0xFF2AA198),
        preset("one-dark", "One Dark", 0xFF1B1E23, 0xFF282C34, 0xFF353B45, 0xFF3E4451, 0xFFDCE0E8, 0xFFB3BAC6, 0xFF61AFEF),
        preset("midnight", "Midnight", 0xFF000000, 0xFF0A0A0A, 0xFF181818, 0xFF262626, 0xFFFFFFFF, 0xFFB0B0B0, 0xFFE8E8E8),
        preset("synthwave", "Synthwave", 0xFF150D26, 0xFF241B3A, 0xFF352954, 0xFF473870, 0xFFFFFFFF, 0xFFC0B3E0, 0xFFFF7EDB),
        preset("ocean", "Ocean", 0xFF06141F, 0xFF0B2030, 0xFF123047, 0xFF1B4260, 0xFFE6F4FF, 0xFF9CBDD4, 0xFF38BDF8),
        preset("sunset", "Sunset", 0xFF1A0E14, 0xFF28141D, 0xFF3D1F2A, 0xFF55293A, 0xFFFFEEE6, 0xFFDAB3AB, 0xFFFF8A5C),
        preset("forest", "Forest", 0xFF0B1510, 0xFF12211A, 0xFF1C3227, 0xFF274436, 0xFFE9F5EC, 0xFFA3C2AE, 0xFF5FD38D),
        preset("cherry", "Cherry", 0xFF17090E, 0xFF240F16, 0xFF3A1823, 0xFF522232, 0xFFFFE9EE, 0xFFDCAEB9, 0xFFFF6B95),
    )

    val DEFAULT_FLAT = preset(
        id = "default",
        name = "Default",
        base = 0xFF000000,
        panel = 0xFF121212,
        raised = 0xFF1F1F1F,
        hover = 0xFF2A2A2A,
        text = 0xFFFFFFFF,
        muted = 0xFFB3B3B3,
        accent = 0xFF1ED760,
    )

    fun find(id: String): ThemePresetSpec? =
        if (id == DEFAULT_FLAT.id) DEFAULT_FLAT else PRESETS.firstOrNull { it.id == id }

    /**
     * Port of Rust `ThemeRule::current()` from `crates/mystify/src/everyday.rs`.
     */
    fun resolveEffectivePresetId(
        selectedId: String,
        scheduleMode: ThemeScheduleMode,
        dayPresetId: String,
        nightPresetId: String,
        dayStartHour: Int,
        dayEndHour: Int,
        currentHour: Int,
        isSystemDark: Boolean,
    ): String = when (scheduleMode) {
        ThemeScheduleMode.MANUAL -> selectedId
        ThemeScheduleMode.SCHEDULE -> {
            val isDay = if (dayStartHour <= dayEndHour) {
                currentHour in dayStartHour until dayEndHour
            } else {
                currentHour >= dayStartHour || currentHour < dayEndHour
            }
            if (isDay) dayPresetId else nightPresetId
        }
        ThemeScheduleMode.SYSTEM -> if (isSystemDark) nightPresetId else dayPresetId
    }

    /**
     * Port of Rust `Palette::theme()` ensuring legibility of white text and dark play icons
     * even when users pick very bright or very dark custom gradient colors.
     */
    fun buildCustomPreset(palette: CustomColorPalette): ThemePresetSpec {
        fun clampSurface(argb: Long): Color {
            val (h, s, v) = colorToHsv(Color(argb.toInt()))
            return Color.hsv(h, s, v.coerceAtMost(0.44f))
        }

        val top = clampSurface(palette.topArgb)
        val bottom = clampSurface(palette.bottomArgb)
        val panel = lerp(lerp(bottom, top, 0.3f), Color.Black, 0.32f)
        val raised = lerp(panel, Color.White, 0.08f)
        val hover = lerp(panel, Color.White, 0.16f)

        val rawAccent = Color(palette.accentArgb.toInt())
        val luma = rawAccent.luminance()
        val accent = if (luma < 0.56f) {
            lerp(rawAccent, Color.White, (0.56f - luma) / (1f - luma))
        } else {
            rawAccent
        }

        return ThemePresetSpec(
            id = "custom",
            name = "Custom",
            baseArgb = 0xFF090914,
            panelArgb = panel.toLongArgb(),
            raisedArgb = raised.toLongArgb(),
            hoverArgb = hover.toLongArgb(),
            textArgb = 0xFFFFFFFF,
            mutedArgb = 0xFFD3D3DF,
            accentArgb = accent.toLongArgb(),
            bgTopArgb = top.toLongArgb(),
            bgBottomArgb = bottom.toLongArgb(),
            bgGlowArgb = accent.copy(alpha = 0.20f).toLongArgb(),
            isBuiltIn = false,
        )
    }

    private fun preset(
        id: String,
        name: String,
        base: Long,
        panel: Long,
        raised: Long,
        hover: Long,
        text: Long,
        muted: Long,
        accent: Long,
    ): ThemePresetSpec = ThemePresetSpec(
        id = id,
        name = name,
        baseArgb = base,
        panelArgb = panel,
        raisedArgb = raised,
        hoverArgb = hover,
        textArgb = text,
        mutedArgb = muted,
        accentArgb = accent,
    )

    private fun Color.toLongArgb(): Long = toArgb().toLong() and 0xFFFFFFFFL

    private fun colorToHsv(color: Color): FloatArray {
        val r = color.red
        val g = color.green
        val b = color.blue
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC == 0f) 0f else delta / maxC
        return floatArrayOf(h, s, maxC)
    }
}
