package com.mystify.android.ui.equalizer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mystify.android.core.audio.dsp.EqPreset
import com.mystify.android.core.audio.dsp.EqPresets
import com.mystify.android.core.designsystem.component.MystifyPillButton
import com.mystify.android.core.designsystem.component.MystifySurface
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.EqConfig
import com.mystify.android.core.model.EqEffect
import com.mystify.android.core.model.VolumeLevel
import com.mystify.android.ui.util.formatSignedDb

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    profile: DeviceAudioProfile,
    spectrumBars: FloatArray,
    autoPreampDb: Float,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleProMode: (Boolean) -> Unit,
    onBandGainChanged: (Int, Float) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onSelectEffect: (EqEffect) -> Unit,
    onToggleAutoPreamp: (Boolean) -> Unit,
    onManualPreampChanged: (Float) -> Unit,
    onNormalizationChanged: (Boolean, VolumeLevel) -> Unit,
    onVolumeChanged: (Float) -> Unit,
    onToggleMute: () -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    val eq = profile.eqConfig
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
            // Header + master toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Equalizer & Effects",
                        color = colors.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Saved for ${profile.deviceName}",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = eq.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.ink,
                        checkedTrackColor = colors.accent,
                    ),
                )
            }

            // Live FFT Spectrum Analyzer
            MystifySurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(shapes.cardRadius),
            ) {
                LiveSpectrumCanvas(
                    bars = spectrumBars,
                    accent = colors.accent,
                    muted = colors.text.copy(alpha = 0.25f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }

            // 6-Band vs 12-Band Pro Mode
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MystifyPillButton(
                    selected = !eq.proMode,
                    onClick = { onToggleProMode(false) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "6-Band",
                        color = if (!eq.proMode) colors.ink else colors.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                MystifyPillButton(
                    selected = eq.proMode,
                    onClick = { onToggleProMode(true) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "12-Band Pro",
                        color = if (eq.proMode) colors.ink else colors.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // 22 Mystify Presets
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqPresets.ALL.forEach { preset ->
                    val selected = profile.eqPresetName == preset.name
                    MystifyPillButton(
                        selected = selected,
                        onClick = { onSelectPreset(preset) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = preset.name,
                            color = if (selected) colors.ink else colors.text,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            // Frequency Band Sliders
            MystifySurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(shapes.cardRadius),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val indices = if (eq.proMode) {
                        (0 until EqConfig.TOTAL_BANDS).toList()
                    } else {
                        EqConfig.BASIC_BAND_INDICES.toList()
                    }
                    indices.forEach { bandIdx ->
                        val gain = eq.gainsDb.getOrElse(bandIdx) { 0f }
                        val freqLabel = EqPresets.BAND_LABELS_12[bandIdx]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${freqLabel}Hz",
                                color = colors.muted,
                                fontSize = 11.sp,
                                modifier = Modifier.width(48.dp),
                            )
                            Slider(
                                value = gain,
                                onValueChange = { onBandGainChanged(bandIdx, it) },
                                valueRange = -EqConfig.MAX_GAIN_DB..EqConfig.MAX_GAIN_DB,
                                enabled = eq.enabled,
                                modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = colors.accent,
                                    activeTrackColor = colors.accent,
                                ),
                            )
                            Text(
                                text = formatSignedDb(gain),
                                color = colors.text,
                                fontSize = 11.sp,
                                modifier = Modifier.width(56.dp),
                            )
                        }
                    }
                }
            }

            // 8 DSP Effects
            Text(
                text = "DSP Effect",
                color = colors.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqEffect.entries.forEach { effect ->
                    val selected = eq.effect == effect
                    MystifyPillButton(
                        selected = selected,
                        onClick = { onSelectEffect(effect) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = effect.label,
                            color = if (selected) colors.ink else colors.text,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            // Preamp (Auto Headroom vs Manual)
            MystifySurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(shapes.cardRadius),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isAuto = eq.preampDb == null
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isAuto) {
                                "Auto Preamp (${formatSignedDb(autoPreampDb)})"
                            } else {
                                "Manual Preamp (${formatSignedDb(eq.preampDb ?: 0f)})"
                            },
                            color = colors.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        MystifyPillButton(
                            selected = isAuto,
                            onClick = { onToggleAutoPreamp(!isAuto) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Auto",
                                color = if (isAuto) colors.ink else colors.text,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (!isAuto) {
                        Slider(
                            value = eq.preampDb ?: 0f,
                            onValueChange = onManualPreampChanged,
                            valueRange = EqConfig.MIN_PREAMP_DB..EqConfig.MAX_PREAMP_DB,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accent,
                                activeTrackColor = colors.accent,
                            ),
                        )
                    }
                }
            }

            // Normalization & Per-Device Volume
            MystifySurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(shapes.cardRadius),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Loudness Normalization",
                            color = colors.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Switch(
                            checked = profile.normalizeEnabled,
                            onCheckedChange = { onNormalizationChanged(it, profile.volumeLevel) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.ink,
                                checkedTrackColor = colors.accent,
                            ),
                        )
                    }
                    if (profile.normalizeEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VolumeLevel.entries.forEach { level ->
                                val selected = profile.volumeLevel == level
                                MystifyPillButton(
                                    selected = selected,
                                    onClick = { onNormalizationChanged(true, level) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "${level.name.lowercase().replaceFirstChar { it.uppercase() }} (${level.targetLufs.toInt()} LUFS)",
                                        color = if (selected) colors.ink else colors.text,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = if (profile.volume <= 0f) {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                },
                                contentDescription = "Mute",
                                tint = colors.accent,
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Slider(
                            value = profile.volume.coerceIn(0f, 1f),
                            onValueChange = onVolumeChanged,
                            valueRange = 0f..1f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accent,
                                activeTrackColor = colors.accent,
                            ),
                        )
                        Text(
                            text = "${(profile.volume.coerceIn(0f, 1f) * 100).toInt()}%",
                            color = colors.muted,
                            fontSize = 11.sp,
                            modifier = Modifier.width(38.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSpectrumCanvas(
    bars: FloatArray,
    accent: Color,
    muted: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.clip(RoundedCornerShape(8.dp))) {
        val count = bars.size.coerceAtLeast(1)
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val brush = Brush.verticalGradient(
            colors = listOf(accent, accent.copy(alpha = 0.35f)),
            startY = 0f,
            endY = size.height,
        )
        for (i in 0 until count) {
            val level = bars[i].coerceIn(0f, 1f)
            val barHeight = (size.height * level).coerceAtLeast(3.dp.toPx())
            val left = i * (barWidth + gap)
            val top = size.height - barHeight
            drawRoundRect(
                brush = if (level > 0.02f) brush else Brush.verticalGradient(listOf(muted, muted)),
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth * 0.45f, barWidth * 0.45f),
            )
        }
    }
}
