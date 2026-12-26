package com.mystify.android.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mystify.android.core.designsystem.component.MystifyPillButton
import com.mystify.android.core.designsystem.component.MystifySurface
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.core.domain.queue.QueueState
import com.mystify.android.core.model.SavedSessionSnapshot
import com.mystify.android.core.model.UpcomingSource
import com.mystify.android.ui.util.formatDurationMs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueAndSessionsSheet(
    queueState: QueueState,
    savedSessions: List<SavedSessionSnapshot>,
    onDismiss: () -> Unit,
    onSelectUpcoming: (Int) -> Unit,
    onMoveUpcoming: (Int, Int) -> Boolean,
    onRemoveUpcoming: (UpcomingSource) -> Unit,
    onClearUpcoming: () -> Unit,
    onResumeSession: (Long) -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSessionsTab by remember { mutableStateOf(false) }

    val haptics = LocalHapticFeedback.current
    val itemStepPx = with(LocalDensity.current) { 64.dp.toPx() }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.popup,
        contentColor = colors.text,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Tabs + Clear
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MystifyPillButton(
                        selected = !showSessionsTab,
                        onClick = { showSessionsTab = false },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "Queue (${queueState.totalUpcomingCount})",
                            color = if (!showSessionsTab) colors.ink else colors.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    MystifyPillButton(
                        selected = showSessionsTab,
                        onClick = { showSessionsTab = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = if (showSessionsTab) colors.ink else colors.text,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Sessions (${savedSessions.size})",
                            color = if (showSessionsTab) colors.ink else colors.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                if (!showSessionsTab && queueState.totalUpcomingCount > 0) {
                    IconButton(onClick = onClearUpcoming) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear queue",
                            tint = colors.muted,
                        )
                    }
                }
            }

            if (!showSessionsTab) {
                Text(
                    text = "${queueState.totalUpcomingCount} upcoming · ${formatDurationMs(queueState.totalUpcomingDurationMs)} total  ·  Long-press handle to drag",
                    color = colors.muted,
                    fontSize = 12.sp,
                )

                if (queueState.upcoming.isEmpty()) {
                    MystifySurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(shapes.cardRadius),
                    ) {
                        Text(
                            text = "Your queue is empty.",
                            color = colors.muted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(
                            items = queueState.upcoming,
                            key = { idx, item -> "${item.source}-${item.track.uri}-$idx" },
                        ) { index, item ->
                            val isDragging = draggingIndex == index
                            val tierLabel = when (item.source) {
                                is UpcomingSource.UserQueue -> "Up Next"
                                is UpcomingSource.Context -> "Context"
                                is UpcomingSource.Autoplay -> "Autoplay"
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .graphicsLayer {
                                        translationY = if (isDragging) dragOffsetY else 0f
                                        scaleX = if (isDragging) 1.02f else 1f
                                        scaleY = if (isDragging) 1.02f else 1f
                                    }
                                    .clip(RoundedCornerShape(shapes.coverRadius))
                                    .background(
                                        if (isDragging) colors.hover else Color.White.copy(alpha = 0.06f),
                                    )
                                    .clickable { onSelectUpcoming(index) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = "Reorder",
                                    tint = colors.muted,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .padding(4.dp)
                                        .pointerInput(index, queueState.upcoming.size) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    draggingIndex = index
                                                    dragOffsetY = 0f
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    val steps = (dragOffsetY / itemStepPx).toInt()
                                                    if (steps != 0) {
                                                        val target = (draggingIndex + steps)
                                                            .coerceIn(0, queueState.upcoming.lastIndex)
                                                        if (target != draggingIndex && onMoveUpcoming(draggingIndex, target)) {
                                                            dragOffsetY -= (target - draggingIndex) * itemStepPx
                                                            draggingIndex = target
                                                        }
                                                    }
                                                },
                                                onDragEnd = {
                                                    draggingIndex = -1
                                                    dragOffsetY = 0f
                                                },
                                                onDragCancel = {
                                                    draggingIndex = -1
                                                    dragOffsetY = 0f
                                                },
                                            )
                                        },
                                )
                                Spacer(Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.track.title,
                                        color = colors.text,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${item.track.displayArtists} · $tierLabel",
                                        color = colors.muted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onMoveUpcoming(index, index - 1) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Move up",
                                        tint = if (index > 0) colors.muted else colors.faint,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onMoveUpcoming(index, index + 1) },
                                    enabled = index < queueState.upcoming.lastIndex,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Move down",
                                        tint = if (index < queueState.upcoming.lastIndex) colors.muted else colors.faint,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveUpcoming(item.source) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove",
                                        tint = colors.muted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "Up to 5 recent listening sessions saved automatically.",
                    color = colors.muted,
                    fontSize = 12.sp,
                )

                if (savedSessions.isEmpty()) {
                    MystifySurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(shapes.cardRadius),
                    ) {
                        Text(
                            text = "No saved sessions yet. Switch playlists to save your current spot.",
                            color = colors.muted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            items = savedSessions,
                            key = { _, session -> session.id },
                        ) { _, session ->
                            MystifySurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(shapes.cardRadius),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = session.label.ifBlank { "Saved Session" },
                                            color = colors.text,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${session.currentTrack.title} · at ${formatDurationMs(session.positionMs)} · ${session.contextTracks.size} tracks",
                                            color = colors.muted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    MystifyPillButton(
                                        selected = true,
                                        onClick = { onResumeSession(session.id) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Resume",
                                            tint = colors.ink,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(2.dp))
                                        Text(
                                            text = "Resume",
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
        }
    }
}
