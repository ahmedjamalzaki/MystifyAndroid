package com.mystify.android.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mystify.android.core.designsystem.component.MystifyPillButton
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.core.model.Track
import com.mystify.android.ui.util.formatDurationMs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalLibrarySheet(
    localTracks: List<Track>,
    sampleTracks: List<Track>,
    isScanning: Boolean,
    onDismiss: () -> Unit,
    onRequestScan: () -> Unit,
    onPlayTrack: (String, String, List<Track>, Int) -> Unit,
    onPlayOnce: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val usingLocal = localTracks.isNotEmpty()
    val shown = if (usingLocal) localTracks else sampleTracks
    val label = if (usingLocal) "Local Music" else "Demo Deck"
    val uri = if (usingLocal) "local:library" else "spotify:playlist:demo"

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = if (usingLocal) "Local Music (${localTracks.size})" else "Library & Demo Deck",
                        color = colors.text,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (usingLocal) "Scanned from device storage" else "Scan device audio or try queue controls",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                MystifyPillButton(
                    selected = !usingLocal,
                    onClick = onRequestScan,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Scan",
                        tint = if (!usingLocal) colors.ink else colors.text,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isScanning) "Scanning…" else "Scan",
                        color = if (!usingLocal) colors.ink else colors.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = shown,
                    key = { idx, t -> "${t.uri}-$idx" },
                ) { index, track ->
                    var menuOpen by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(shapes.coverRadius))
                            .background(Color.White.copy(alpha = 0.06f))
                            .clickable {
                                onPlayTrack(label, uri, shown, index)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = colors.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${track.displayArtists} · ${formatDurationMs(track.durationMs)}",
                                color = colors.muted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Options",
                                tint = colors.muted,
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Play Once") },
                                onClick = {
                                    menuOpen = false
                                    onPlayOnce(track)
                                    onDismiss()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Play Next") },
                                onClick = {
                                    menuOpen = false
                                    onPlayNext(track)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Add to Queue") },
                                onClick = {
                                    menuOpen = false
                                    onAddToQueue(track)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
