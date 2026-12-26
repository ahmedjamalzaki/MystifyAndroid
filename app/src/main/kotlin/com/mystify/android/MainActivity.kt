package com.mystify.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mystify.android.core.audio.service.PlaybackServiceConnector
import com.mystify.android.core.designsystem.theme.MystifyTheme
import com.mystify.android.ui.equalizer.EqualizerSheet
import com.mystify.android.ui.library.LocalLibrarySheet
import com.mystify.android.ui.player.NowPlayingScreen
import com.mystify.android.ui.player.PlayerViewModel
import com.mystify.android.ui.queue.QueueAndSessionsSheet
import com.mystify.android.ui.theme.AppearanceSheet
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var serviceConnector: PlaybackServiceConnector

    override fun onStart() {
        super.onStart()
        serviceConnector.connect()
    }

    override fun onStop() {
        serviceConnector.disconnect()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MystifyAppRoot()
        }
    }
}

@Composable
private fun MystifyAppRoot(
    vm: PlayerViewModel = viewModel(),
) {
    val context = LocalContext.current
    val themeState by vm.themeState.collectAsStateWithLifecycle()
    val queueState by vm.queueState.collectAsStateWithLifecycle()
    val playbackState by vm.playbackState.collectAsStateWithLifecycle()
    val savedSessions by vm.savedSessions.collectAsStateWithLifecycle()
    val deviceProfile by vm.deviceProfile.collectAsStateWithLifecycle()
    val localTracks by vm.localTracks.collectAsStateWithLifecycle()
    val isScanningLocal by vm.isScanningLocal.collectAsStateWithLifecycle()
    val spectrumBars by vm.spectrumBars.collectAsStateWithLifecycle()
    val autoPreampDb by vm.autoPreampDb.collectAsStateWithLifecycle()

    var showEqSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showLibrarySheet by remember { mutableStateOf(false) }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.scanLocalMusic()
    }

    val requestLocalScan = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            audioPermission,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.scanLocalMusic()
        } else {
            permissionLauncher.launch(audioPermission)
        }
    }

    // Seed demo queue on first launch so shuffle/queue/undo/sleep controls work out of the box.
    LaunchedEffect(Unit) {
        vm.loadDemoQueueIfEmpty()
        if (
            ContextCompat.checkSelfPermission(context, audioPermission) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            vm.scanLocalMusic()
        }
    }

    // Only poll FFT spectrum while the Equalizer sheet is open (zero CPU overhead when closed).
    LaunchedEffect(showEqSheet) {
        vm.setSpectrumVisible(showEqSheet)
    }

    MystifyTheme(state = themeState) {
        NowPlayingScreen(
            queueState = queueState,
            playbackState = playbackState,
            deviceProfile = deviceProfile,
            onTogglePlayPause = vm::togglePlayPause,
            onNext = vm::next,
            onPrevious = vm::previous,
            onSeekTo = vm::seekTo,
            onToggleShuffle = vm::toggleShuffle,
            onSelectShuffleMode = vm::setShuffleMode,
            onCycleRepeat = { vm.cycleRepeatMode() },
            onSnoozeCurrent = vm::snoozeCurrentTrack,
            onStartSleepMinutes = vm::startSleepTimerMinutes,
            onStartSleepEndOfTrack = vm::startSleepTimerEndOfTrack,
            onCancelSleepTimer = vm::cancelSleepTimer,
            onToggleSleepFade = vm::setSleepFadeEnabled,
            onUndo = vm::undo,
            onOpenEqualizer = { showEqSheet = true },
            onOpenQueue = { showQueueSheet = true },
            onOpenAppearance = { showAppearanceSheet = true },
            onOpenLibrary = { showLibrarySheet = true },
            onDismissError = vm::clearError,
        )

        if (showEqSheet) {
            EqualizerSheet(
                profile = deviceProfile,
                spectrumBars = spectrumBars,
                autoPreampDb = autoPreampDb,
                onDismiss = { showEqSheet = false },
                onToggleEnabled = vm::setEqEnabled,
                onToggleProMode = vm::setEqProMode,
                onBandGainChanged = vm::setEqBandGain,
                onSelectPreset = vm::applyEqPreset,
                onSelectEffect = vm::setEqEffect,
                onToggleAutoPreamp = vm::setAutoPreamp,
                onManualPreampChanged = vm::setManualPreamp,
                onNormalizationChanged = vm::setNormalization,
                onVolumeChanged = vm::setVolume,
                onToggleMute = { vm.toggleMute() },
            )
        }

        if (showQueueSheet) {
            QueueAndSessionsSheet(
                queueState = queueState,
                savedSessions = savedSessions,
                onDismiss = { showQueueSheet = false },
                onSelectUpcoming = vm::selectUpcoming,
                onMoveUpcoming = vm::moveUpcoming,
                onRemoveUpcoming = { source -> vm.removeUpcoming(source) },
                onClearUpcoming = { vm.clearUpcoming() },
                onResumeSession = vm::resumeSession,
            )
        }

        if (showAppearanceSheet) {
            AppearanceSheet(
                themeState = themeState,
                onDismiss = { showAppearanceSheet = false },
                onUpdateTheme = vm::updateTheme,
            )
        }

        if (showLibrarySheet) {
            LocalLibrarySheet(
                localTracks = localTracks,
                sampleTracks = vm.sampleTracks,
                isScanning = isScanningLocal,
                onDismiss = { showLibrarySheet = false },
                onRequestScan = requestLocalScan,
                onPlayTrack = vm::playTracks,
                onPlayOnce = vm::playOnce,
                onPlayNext = vm::playNext,
                onAddToQueue = vm::addToQueue,
            )
        }
    }
}
