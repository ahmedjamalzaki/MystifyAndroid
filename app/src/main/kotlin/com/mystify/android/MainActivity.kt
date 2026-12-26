package com.mystify.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mystify.android.core.designsystem.component.MystifyBackdrop
import com.mystify.android.core.designsystem.component.MystifyPillButton
import com.mystify.android.core.designsystem.component.MystifySurface
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.ui.RustPlayerViewModel
import com.mystify.android.ui.theme.AppearanceSheet
import dagger.hilt.android.AndroidEntryPoint
import uniffi.mystify_android.FfiDeviceCode
import uniffi.mystify_android.FfiPlayerState
import uniffi.mystify_android.FfiRepeatMode
import uniffi.mystify_android.FfiShuffleMode
import java.util.Locale

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MystifyNativeApp()
        }
    }
}

@Composable
private fun MystifyNativeApp(
    vm: RustPlayerViewModel = viewModel(),
) {
    val context = LocalContext.current
    val themeState by vm.themeState.collectAsStateWithLifecycle()
    val playerState by vm.playerState.collectAsStateWithLifecycle()
    val deviceCode by vm.deviceCode.collectAsStateWithLifecycle()
    val statusMessage by vm.statusMessage.collectAsStateWithLifecycle()
    val isBusy by vm.isBusy.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val searchResults by vm.searchResults.collectAsStateWithLifecycle()
    val activeTitle by vm.activeTracksTitle.collectAsStateWithLifecycle()
    val activeUri by vm.activeTracksUri.collectAsStateWithLifecycle()
    val activeTracks by vm.activeTracks.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val spectrumBars by vm.spectrumBars.collectAsStateWithLifecycle()
    val eqEnabled by vm.eqEnabled.collectAsStateWithLifecycle()
    val eqGains by vm.eqGains.collectAsStateWithLifecycle()
    val shuffleMode by vm.shuffleMode.collectAsStateWithLifecycle()

    var tab by remember { mutableIntStateOf(0) } // 0=Home, 1=Library, 2=Search, 3=Lyrics, 4=EQ
    var searchQuery by remember { mutableStateOf("") }
    var showAppearance by remember { mutableStateOf(false) }

    LaunchedEffect(tab) {
        vm.setSpectrumVisible(tab == 4)
        if (tab == 3) vm.loadLyricsForCurrent()
    }

    MystifyTheme(state = themeState) {
        val colors = MystifyTheme.colors
        val shapes = MystifyTheme.shapes

        MystifyBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (playerState?.signedIn == true) "Mystify" else "Mystify · Rust",
                        color = colors.text,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row {
                        IconButton(onClick = { showAppearance = true }) {
                            Icon(Icons.Rounded.Palette, contentDescription = "Themes", tint = colors.text)
                        }
                        if (playerState?.signedIn == true) {
                            IconButton(onClick = vm::logout) {
                                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Logout", tint = colors.muted)
                            }
                        }
                    }
                }

                statusMessage?.let { msg ->
                    MystifySurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable(onClick = vm::clearStatus),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = msg,
                            color = colors.accent,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                if (playerState?.signedIn != true) {
                    SpotifyDeviceLoginCard(
                        deviceCode = deviceCode,
                        isBusy = isBusy,
                        onStartLogin = vm::startSpotifyLogin,
                        onOpenBrowser = { url ->
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                } else {
                    // Navigation Pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val tabs = listOf(
                            Triple(0, "Home", Icons.Rounded.Home),
                            Triple(1, "Library", Icons.Rounded.LibraryMusic),
                            Triple(2, "Search", Icons.Rounded.Search),
                            Triple(3, "Lyrics", Icons.Rounded.Lyrics),
                            Triple(4, "EQ", Icons.Rounded.GraphicEq),
                        )
                        tabs.forEach { (idx, label, icon) ->
                            val selected = tab == idx
                            MystifyPillButton(
                                selected = selected,
                                onClick = { tab = idx },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = label,
                                    tint = if (selected) colors.ink else colors.text,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = label,
                                    color = if (selected) colors.ink else colors.text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    // Active Content Area
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val openTitle = activeTitle
                        if (openTitle != null && tab <= 2) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                ) {
                                    IconButton(onClick = vm::closeActiveTracks) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.text)
                                    }
                                    Text(
                                        text = openTitle,
                                        color = colors.text,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    itemsIndexed(activeTracks) { index, track ->
                                        TrackRow(
                                            title = track.title,
                                            subtitle = track.artistNames,
                                            durationMs = track.durationMs,
                                            onClick = { vm.playTracks(openTitle, activeUri, activeTracks, index) },
                                        )
                                    }
                                }
                            }
                        } else {
                            when (tab) {
                                0 -> LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    home?.sections?.forEach { section ->
                                        item {
                                            Text(
                                                text = section.title,
                                                color = colors.text,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(bottom = 4.dp),
                                            )
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                section.cards.forEach { card ->
                                                    MystifySurface(
                                                        modifier = Modifier
                                                            .width(148.dp)
                                                            .clickable { vm.openCard(card) },
                                                        shape = RoundedCornerShape(shapes.cardRadius),
                                                    ) {
                                                        Column(modifier = Modifier.padding(12.dp)) {
                                                            Text(
                                                                text = card.title,
                                                                color = colors.text,
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            if (card.subtitle.isNotBlank()) {
                                                                Text(
                                                                    text = card.subtitle,
                                                                    color = colors.muted,
                                                                    fontSize = 11.sp,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (isBusy && home == null) {
                                        item { CircularProgressIndicator(color = colors.accent) }
                                    }
                                }

                                1 -> LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    itemsIndexed(library) { _, item ->
                                        MystifySurface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { vm.openUri(item.uri, item.name) },
                                            shape = RoundedCornerShape(shapes.coverRadius),
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Text(
                                                    text = item.name,
                                                    color = colors.text,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = item.subtitle.ifBlank { item.kind },
                                                    color = colors.muted,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }

                                2 -> Column(modifier = Modifier.fillMaxSize()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            placeholder = { Text("Search Spotify…") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        MystifyPillButton(selected = true, onClick = { vm.search(searchQuery) }) {
                                            Text("Go", color = colors.ink, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    val tracks = searchResults?.tracks.orEmpty()
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        itemsIndexed(tracks) { index, track ->
                                            TrackRow(
                                                title = track.title,
                                                subtitle = track.artistNames,
                                                durationMs = track.durationMs,
                                                onClick = { vm.playTracks("Search: $searchQuery", "", tracks, index) },
                                            )
                                        }
                                    }
                                }

                                3 -> {
                                    val currentLyrics = lyrics
                                    if (currentLyrics == null) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            MystifyPillButton(onClick = vm::loadLyricsForCurrent) {
                                                Text("Load Synced Lyrics", color = colors.text)
                                            }
                                        }
                                    } else {
                                        val posMs = playerState?.positionMs ?: 0uL
                                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            itemsIndexed(currentLyrics.lines) { _, line ->
                                                val isActive = line.startMs <= posMs
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { vm.seekMs(line.startMs.toLong()) }
                                                        .padding(vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = line.words,
                                                        color = if (isActive) colors.text else colors.muted.copy(alpha = 0.65f),
                                                        fontSize = if (isActive) 18.sp else 15.sp,
                                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                                    )
                                                    if (line.romanized.isNotBlank()) {
                                                        Text(
                                                            text = line.romanized,
                                                            color = colors.accent.copy(alpha = 0.8f),
                                                            fontSize = 12.sp,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                4 -> Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Rust DSP Equalizer & FFT", color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        Switch(checked = eqEnabled, onCheckedChange = vm::setEqEnabled)
                                    }
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(92.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.Black.copy(alpha = 0.25f)),
                                    ) {
                                        val count = spectrumBars.size.coerceAtLeast(1)
                                        val gap = 4.dp.toPx()
                                        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                                        val brush = Brush.verticalGradient(listOf(colors.accent, colors.accent.copy(alpha = 0.3f)))
                                        for (i in 0 until count) {
                                            val h = (size.height * spectrumBars[i].coerceIn(0f, 1f)).coerceAtLeast(3f)
                                            drawRoundRect(
                                                brush = brush,
                                                topLeft = Offset(i * (barW + gap), size.height - h),
                                                size = Size(barW, h),
                                                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                                            )
                                        }
                                    }
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        val labels = listOf("30", "60", "95", "150", "250", "400", "630", "1k", "2.4k", "4.8k", "8k", "15k")
                                        itemsIndexed(eqGains) { idx, gain ->
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("${labels.getOrElse(idx) { "" }}Hz", color = colors.muted, fontSize = 11.sp, modifier = Modifier.width(46.dp))
                                                Slider(
                                                    value = gain,
                                                    onValueChange = { vm.setEqBandGain(idx, it) },
                                                    valueRange = -6f..6f,
                                                    enabled = eqEnabled,
                                                    modifier = Modifier.weight(1f),
                                                    colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent),
                                                )
                                                Text(String.format(Locale.US, "%+.1f", gain), color = colors.text, fontSize = 11.sp, modifier = Modifier.width(40.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Rust Player Bar
                    playerState?.let { state ->
                        RustNowPlayingBar(
                            state = state,
                            shuffleMode = shuffleMode,
                            onTogglePause = vm::togglePause,
                            onNext = vm::next,
                            onPrevious = vm::previous,
                            onSeekMs = vm::seekMs,
                            onToggleShuffle = vm::toggleShuffle,
                            onSelectShuffleMode = vm::setShuffleMode,
                            onCycleRepeat = vm::cycleRepeat,
                        )
                    }
                }
            }

            if (showAppearance) {
                AppearanceSheet(
                    themeState = themeState,
                    onDismiss = { showAppearance = false },
                    onUpdateTheme = vm::updateTheme,
                )
            }
        }
    }
}

@Composable
private fun SpotifyDeviceLoginCard(
    deviceCode: FfiDeviceCode?,
    isBusy: Boolean,
    onStartLogin: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        MystifySurface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(shapes.panelRadius),
            elevated = true,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Connect Spotify",
                    color = colors.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Powered directly by Mystify's native Rust engine (mystify-core + mystify-player + cpal/AAudio).",
                    color = colors.muted,
                    fontSize = 13.sp,
                )
                if (deviceCode != null) {
                    Text(
                        text = deviceCode.userCode,
                        color = colors.accent,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val targetUrl = deviceCode.verificationUriComplete.ifBlank { deviceCode.verificationUri }
                    MystifyPillButton(selected = true, onClick = { onOpenBrowser(targetUrl) }) {
                        Text("Open Spotify Approval", color = colors.ink, fontWeight = FontWeight.Bold)
                    }
                } else if (isBusy) {
                    CircularProgressIndicator(color = colors.accent)
                } else {
                    MystifyPillButton(selected = true, onClick = onStartLogin) {
                        Text("Sign in with Spotify", color = colors.ink, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(
    title: String,
    subtitle: String,
    durationMs: ULong,
    onClick: () -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(shapes.coverRadius))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(formatMs(durationMs), color = colors.muted, fontSize = 11.sp)
    }
}

@Composable
private fun RustNowPlayingBar(
    state: FfiPlayerState,
    shuffleMode: FfiShuffleMode,
    onTogglePause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onSelectShuffleMode: (FfiShuffleMode) -> Unit,
    onCycleRepeat: () -> Unit,
) {
    val colors = MystifyTheme.colors
    val shapes = MystifyTheme.shapes
    val track = state.nowPlaying
    val dur = state.durationMs.toLong().coerceAtLeast(1L)
    val pos = (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

    MystifySurface(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        shape = RoundedCornerShape(shapes.cardRadius),
        elevated = true,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "Ready to play",
                        color = colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(track?.artistNames.orEmpty().ifBlank { state.username })
                            if (state.audioBackend.isNotBlank()) append(" · ${state.audioBackend}")
                        },
                        color = colors.muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "${formatMs(state.positionMs)} / ${formatMs(state.durationMs)}",
                    color = colors.muted,
                    fontSize = 11.sp,
                )
            }
            Slider(
                value = pos,
                onValueChange = { onSeekMs((it * dur).toLong()) },
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent),
                modifier = Modifier.height(22.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (state.shuffle) colors.accent else colors.muted,
                    )
                }
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = colors.text)
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.playBg)
                        .clickable(onClick = onTogglePause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (state.playing && !state.paused) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = colors.playContent,
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = colors.text)
                }
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        imageVector = if (state.repeatMode == FfiRepeatMode.TRACK) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Repeat",
                        tint = if (state.repeatMode != FfiRepeatMode.OFF) colors.accent else colors.muted,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FfiShuffleMode.entries.forEach { mode ->
                    val selected = shuffleMode == mode
                    MystifyPillButton(
                        selected = selected,
                        onClick = { onSelectShuffleMode(mode) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                            color = if (selected) colors.ink else colors.text,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}

private fun formatMs(ms: ULong): String {
    val totalSec = (ms / 1000uL).toLong()
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", m, s)
}
