package com.mystify.android.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mystify.android.core.audio.controller.PlaybackUiState
import com.mystify.android.core.designsystem.component.MystifyBackdrop
import com.mystify.android.core.designsystem.component.MystifyPillButton
import com.mystify.android.core.designsystem.component.MystifySurface
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.core.domain.queue.QueueState
import com.mystify.android.core.domain.queue.SleepTimerState
import com.mystify.android.core.model.AudioDeviceType
import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.RepeatMode
import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.ui.util.formatDurationMs

@Composable
fun NowPlayingScreen(
    queueState: QueueState,
    playbackState: PlaybackUiState,
    deviceProfile: DeviceAudioProfile,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onSelectShuffleMode: (ShuffleMode) -> Unit,
    onCycleRepeat: () -> Unit,
    onSnoozeCurrent: (Int) -> Unit,
    onStartSleepMinutes: (Int) -> Unit,
    onStartSleepEndOfTrack: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onToggleSleepFade: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenLibrary: () -> Unit,
    onDismissError: () -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    val track = queueState.currentTrack

    val durationMs = maxOf(playbackState.durationMs, track?.durationMs ?: 0L, 1L)
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragSeekFraction by remember { mutableFloatStateOf(0f) }
    val progressFraction = if (isDraggingSeek) {
        dragSeekFraction
    } else {
        (playbackState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    var snoozeMenuExpanded by remember { mutableStateOf(false) }
    var sleepMenuExpanded by remember { mutableStateOf(false) }

    MystifyBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Header: Active Output Device + Library + Appearance
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MystifyPillButton(
                        onClick = onOpenEqualizer,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = deviceIcon(deviceProfile.deviceType),
                            contentDescription = "Audio output",
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = deviceProfile.deviceName,
                            color = colors.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = onOpenLibrary) {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = "Local Library",
                                tint = colors.text,
                            )
                        }
                        IconButton(onClick = onOpenAppearance) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "Appearance",
                                tint = colors.text,
                            )
                        }
                    }
                }

                // Artwork Showcase Card
                MystifySurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.06f),
                    shape = RoundedCornerShape(shapes.panelRadius),
                    elevated = true,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        colors.accent.copy(alpha = 0.34f),
                                        colors.bgTop.copy(alpha = 0.68f),
                                        colors.bgBottom.copy(alpha = 0.85f),
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = colors.text.copy(alpha = 0.85f),
                            modifier = Modifier.size(86.dp),
                        )

                        // Context / Status Badges
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (queueState.isPlayOnceActive) {
                                StatusBadge(text = "Play Once", accent = colors.accent, ink = colors.ink)
                            }
                            if (queueState.sleepTimer != SleepTimerState.Off) {
                                val sleepLabel = when (val st = queueState.sleepTimer) {
                                    is SleepTimerState.Countdown -> "${st.totalMinutes}m Sleep"
                                    is SleepTimerState.EndOfTrack -> "Sleep at end"
                                    SleepTimerState.Off -> ""
                                }
                                StatusBadge(text = sleepLabel, accent = colors.accent, ink = colors.ink)
                            }
                        }

                        if (queueState.contextLabel.isNotBlank()) {
                            Text(
                                text = queueState.contextLabel,
                                color = colors.text.copy(alpha = 0.82f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(14.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.28f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Track Metadata + Quick Snooze
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: "Select a song to play",
                            color = colors.text,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = track?.displayArtists?.ifBlank { "Local Library & Queue Ready" }
                                ?: "Tap Library to scan device audio",
                            color = colors.muted,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { snoozeMenuExpanded = true },
                            enabled = track != null,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Snooze,
                                contentDescription = "Snooze song",
                                tint = if (track != null) colors.muted else colors.faint,
                            )
                        }
                        DropdownMenu(
                            expanded = snoozeMenuExpanded,
                            onDismissRequest = { snoozeMenuExpanded = false },
                        ) {
                            listOf(1, 7, 30).forEach { days ->
                                DropdownMenuItem(
                                    text = { Text("Snooze for $days ${if (days == 1) "day" else "days"}") },
                                    onClick = {
                                        snoozeMenuExpanded = false
                                        onSnoozeCurrent(days)
                                    },
                                )
                            }
                        }
                    }
                }

                // Seek Bar
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = progressFraction,
                        onValueChange = { fraction ->
                            isDraggingSeek = true
                            dragSeekFraction = fraction
                        },
                        onValueChangeFinished = {
                            isDraggingSeek = false
                            onSeekTo((dragSeekFraction * durationMs).toLong())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accent,
                            activeTrackColor = colors.accent,
                            inactiveTrackColor = colors.text.copy(alpha = 0.20f),
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val displayPos = if (isDraggingSeek) {
                            (dragSeekFraction * durationMs).toLong()
                        } else {
                            playbackState.positionMs
                        }
                        Text(
                            text = formatDurationMs(displayPos),
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = formatDurationMs(track?.durationMs ?: playbackState.durationMs),
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                }

                // Primary Transport Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (queueState.shuffleEnabled) colors.accent else colors.muted,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    IconButton(onClick = onPrevious, modifier = Modifier.size(52.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = colors.text,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(colors.playBg)
                            .clickable(onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            tint = colors.playContent,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(52.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = colors.text,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    IconButton(onClick = onCycleRepeat) {
                        Icon(
                            imageVector = when (queueState.repeatMode) {
                                RepeatMode.TRACK -> Icons.Rounded.RepeatOne
                                else -> Icons.Rounded.Repeat
                            },
                            contentDescription = "Repeat",
                            tint = if (queueState.repeatMode != RepeatMode.OFF) colors.accent else colors.muted,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                // Shuffle Style Selector (Live switch without interrupting current song)
                MystifySurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(shapes.cardRadius),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShuffleMode.entries.forEach { mode ->
                            val selected = queueState.shuffleMode == mode
                            MystifyPillButton(
                                modifier = Modifier.weight(1f),
                                selected = selected,
                                onClick = { onSelectShuffleMode(mode) },
                                contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp),
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = when (mode) {
                                            ShuffleMode.RANDOM -> "Random"
                                            ShuffleMode.BALANCED -> "Balanced"
                                            ShuffleMode.FRESH -> "Fresh"
                                        },
                                        color = if (selected) colors.ink else colors.text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Action Strip: Play Once, Sleep Timer, Equalizer, Queue
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    QuickActionTile(
                        icon = Icons.Rounded.Replay,
                        label = "Play Once",
                        active = queueState.isPlayOnceActive,
                        onClick = onOpenLibrary,
                        modifier = Modifier.weight(1f),
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        QuickActionTile(
                            icon = Icons.Rounded.Bedtime,
                            label = if (queueState.sleepTimer == SleepTimerState.Off) "Sleep" else "Active",
                            active = queueState.sleepTimer != SleepTimerState.Off,
                            onClick = { sleepMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        DropdownMenu(
                            expanded = sleepMenuExpanded,
                            onDismissRequest = { sleepMenuExpanded = false },
                        ) {
                            listOf(15, 30, 60).forEach { mins ->
                                DropdownMenuItem(
                                    text = { Text("$mins minutes") },
                                    onClick = {
                                        sleepMenuExpanded = false
                                        onStartSleepMinutes(mins)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("End of current track") },
                                onClick = {
                                    sleepMenuExpanded = false
                                    onStartSleepEndOfTrack()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (queueState.sleepFadeEnabled) "Disable 60s fade" else "Enable 60s fade")
                                },
                                onClick = {
                                    sleepMenuExpanded = false
                                    onToggleSleepFade(!queueState.sleepFadeEnabled)
                                },
                            )
                            if (queueState.sleepTimer != SleepTimerState.Off) {
                                DropdownMenuItem(
                                    text = { Text("Cancel sleep timer") },
                                    onClick = {
                                        sleepMenuExpanded = false
                                        onCancelSleepTimer()
                                    },
                                )
                            }
                        }
                    }

                    QuickActionTile(
                        icon = Icons.Rounded.GraphicEq,
                        label = if (deviceProfile.eqConfig.enabled) "EQ On" else "EQ",
                        active = deviceProfile.eqConfig.enabled,
                        onClick = onOpenEqualizer,
                        modifier = Modifier.weight(1f),
                    )

                    QuickActionTile(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        label = "Queue (${queueState.totalUpcomingCount})",
                        active = false,
                        onClick = onOpenQueue,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Inline Playback Error Banner
                playbackState.lastError?.let { message ->
                    MystifySurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onDismissError),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = "$message  ·  Tap to dismiss",
                            color = Color(0xFFFFB4AB),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                Spacer(Modifier.height(68.dp))
            }

            // Floating 30-second Undo Banner
            AnimatedVisibility(
                visible = queueState.canUndo,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                MystifySurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevated = true,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = queueState.undoLabel ?: "Action can be undone",
                            color = colors.text,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        MystifyPillButton(
                            selected = true,
                            onClick = onUndo,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Undo,
                                contentDescription = "Undo",
                                tint = colors.ink,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Undo",
                                color = colors.ink,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MystifyTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) colors.accent else colors.muted,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            color = if (active) colors.accent else colors.muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatusBadge(
    text: String,
    accent: Color,
    ink: Color,
) {
    Text(
        text = text,
        color = ink,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accent.copy(alpha = 0.92f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private fun deviceIcon(type: AudioDeviceType): ImageVector = when (type) {
    AudioDeviceType.BLUETOOTH_A2DP -> Icons.Rounded.BluetoothAudio
    AudioDeviceType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioDeviceType.USB_AUDIO -> Icons.Rounded.Usb
    AudioDeviceType.SPEAKER, AudioDeviceType.OTHER -> Icons.Rounded.Speaker
}
