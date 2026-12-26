package com.mystify.android.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mystify.android.core.designsystem.component.MystifyPillButton
import com.mystify.android.core.designsystem.theme.BuiltInThemes
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.core.designsystem.theme.MystifyThemeState
import com.mystify.android.core.model.GlassQuality
import com.mystify.android.core.model.ThemeSkin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSheet(
    themeState: MystifyThemeState,
    onDismiss: () -> Unit,
    onUpdateTheme: ((MystifyThemeState) -> MystifyThemeState) -> Unit,
) {
    val colors = MystifyTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.popup,
        contentColor = colors.text,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Appearance & Themes",
                color = colors.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )

            // Liquid Glass vs Flat
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MystifyPillButton(
                    selected = themeState.skin == ThemeSkin.LIQUID_GLASS,
                    onClick = { onUpdateTheme { it.copy(skin = ThemeSkin.LIQUID_GLASS) } },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (themeState.skin == ThemeSkin.LIQUID_GLASS) colors.ink else colors.text,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Liquid Glass",
                        color = if (themeState.skin == ThemeSkin.LIQUID_GLASS) colors.ink else colors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                MystifyPillButton(
                    selected = themeState.skin == ThemeSkin.FLAT,
                    onClick = { onUpdateTheme { it.copy(skin = ThemeSkin.FLAT) } },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = if (themeState.skin == ThemeSkin.FLAT) colors.ink else colors.text,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Flat",
                        color = if (themeState.skin == ThemeSkin.FLAT) colors.ink else colors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // 15 Built-in presets
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BuiltInThemes.PRESETS.forEach { preset ->
                    val selected = themeState.presetId == preset.id
                    MystifyPillButton(
                        selected = selected,
                        onClick = { onUpdateTheme { it.copy(presetId = preset.id) } },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(preset.accentArgb.toInt())),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = preset.name,
                            color = if (selected) colors.ink else colors.text,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            if (themeState.skin == ThemeSkin.LIQUID_GLASS) {
                Text(
                    text = "Glass Quality (${if (MystifyTheme.glass.useNativeBlur) "Native RenderEffect Blur" else "Gradient Fallback"})",
                    color = colors.muted,
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassQuality.entries.forEach { quality ->
                        val selected = themeState.glassQuality == quality
                        MystifyPillButton(
                            selected = selected,
                            onClick = { onUpdateTheme { it.copy(glassQuality = quality) } },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = quality.name,
                                color = if (selected) colors.ink else colors.text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                Text(
                    text = "Blur Intensity: ${themeState.blurRadiusDp.toInt()} dp",
                    color = colors.muted,
                    fontSize = 12.sp,
                )
                Slider(
                    value = themeState.blurRadiusDp,
                    onValueChange = { value -> onUpdateTheme { it.copy(blurRadiusDp = value) } },
                    valueRange = 0f..48f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                    ),
                )
            }

            Text(
                text = "Corner Radius: ${themeState.cardRadiusDp.toInt()} dp",
                color = colors.muted,
                fontSize = 12.sp,
            )
            Slider(
                value = themeState.cardRadiusDp,
                onValueChange = { value ->
                    onUpdateTheme {
                        it.copy(
                            cardRadiusDp = value,
                            panelRadiusDp = (value + 6f).coerceAtMost(40f),
                        )
                    }
                },
                valueRange = 0f..30f,
                colors = SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent,
                ),
            )
        }
    }
}
