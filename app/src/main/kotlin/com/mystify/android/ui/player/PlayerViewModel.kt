package com.mystify.android.ui.player

import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.mystify.android.core.audio.controller.MystifyPlaybackController
import com.mystify.android.core.audio.controller.PlaybackUiState
import com.mystify.android.core.audio.device.DeviceAudioProfileCoordinator
import com.mystify.android.core.audio.dsp.EqPreset
import com.mystify.android.core.audio.dsp.EqPresets
import com.mystify.android.core.audio.dsp.MystifyAudioProcessor
import com.mystify.android.core.audio.dsp.SpectrumAnalyzer
import com.mystify.android.core.audio.provider.LocalAudioStreamProvider
import com.mystify.android.core.designsystem.theme.MystifyThemeState
import com.mystify.android.core.domain.queue.QueueState
import com.mystify.android.core.model.ArtistRef
import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.EqConfig
import com.mystify.android.core.model.EqEffect
import com.mystify.android.core.model.RepeatMode
import com.mystify.android.core.model.SavedSessionSnapshot
import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.core.model.SnoozedTrack
import com.mystify.android.core.model.Track
import com.mystify.android.core.model.UpcomingSource
import com.mystify.android.core.model.VolumeLevel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(UnstableApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: MystifyPlaybackController,
    private val profileCoordinator: DeviceAudioProfileCoordinator,
    private val audioProcessor: MystifyAudioProcessor,
    private val localAudioProvider: LocalAudioStreamProvider,
) : ViewModel() {

    val queueState: StateFlow<QueueState> = playbackController.queueState
    val playbackState: StateFlow<PlaybackUiState> = playbackController.playbackUiState
    val savedSessions: StateFlow<List<SavedSessionSnapshot>> = playbackController.savedSessions
    val activeSnoozes: StateFlow<List<SnoozedTrack>> = playbackController.activeSnoozes
    val deviceProfile: StateFlow<DeviceAudioProfile> = profileCoordinator.currentProfile

    private val _themeState = MutableStateFlow(MystifyThemeState())
    val themeState: StateFlow<MystifyThemeState> = _themeState.asStateFlow()

    private val _localTracks = MutableStateFlow<List<Track>>(emptyList())
    val localTracks: StateFlow<List<Track>> = _localTracks.asStateFlow()

    private val _isScanningLocal = MutableStateFlow(false)
    val isScanningLocal: StateFlow<Boolean> = _isScanningLocal.asStateFlow()

    private val _spectrumBars = MutableStateFlow(FloatArray(SpectrumAnalyzer.DEFAULT_BAR_COUNT))
    val spectrumBars: StateFlow<FloatArray> = _spectrumBars.asStateFlow()

    private val _autoPreampDb = MutableStateFlow(0f)
    val autoPreampDb: StateFlow<Float> = _autoPreampDb.asStateFlow()

    private val spectrumAnalyzer = SpectrumAnalyzer(SpectrumAnalyzer.DEFAULT_BAR_COUNT)
    private val spectrumScratch = FloatArray(SpectrumAnalyzer.DEFAULT_BAR_COUNT)
    private var spectrumJob: Job? = null

    val sampleTracks: List<Track> = listOf(
        sampleTrack("1", "Midnight Echo", "Artist A", 214_000L),
        sampleTrack("2", "Neon Horizon", "Artist A", 198_000L),
        sampleTrack("3", "Velvet Rain", "Artist A", 242_000L),
        sampleTrack("4", "Glass Drift", "Artist B", 185_000L),
        sampleTrack("5", "Lunar Pulse", "Artist B", 226_000L),
        sampleTrack("6", "Cedar Sky", "Artist C", 204_000L),
        sampleTrack("7", "Dawn Signal", "Artist C", 192_000L),
        sampleTrack("8", "Paper Lantern", "Artist D", 231_000L),
    )

    init {
        viewModelScope.launch {
            profileCoordinator.currentProfile.collect { profile ->
                _autoPreampDb.value = MystifyAudioProcessor.computePreampDb(
                    profile.eqConfig,
                    audioProcessor.currentSampleRateHz(),
                )
            }
        }
    }

    /**
     * Polls FFT spectrum only while the equalizer sheet is visible so the lock-free
     * audio tap lease expires to 0 and costs zero CPU otherwise.
     */
    fun setSpectrumVisible(visible: Boolean) {
        if (!visible) {
            spectrumJob?.cancel()
            spectrumJob = null
            spectrumAnalyzer.reset(spectrumScratch)
            _spectrumBars.value = FloatArray(SpectrumAnalyzer.DEFAULT_BAR_COUNT)
            return
        }
        if (spectrumJob != null) return
        spectrumJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                spectrumAnalyzer.readBars(
                    tap = audioProcessor.spectrumTap,
                    sampleRateHz = audioProcessor.currentSampleRateHz(),
                    outLevels = spectrumScratch,
                )
                _spectrumBars.value = spectrumScratch.copyOf()
                delay(SPECTRUM_FRAME_MS)
            }
        }
    }

    fun scanLocalMusic() {
        if (_isScanningLocal.value) return
        viewModelScope.launch {
            _isScanningLocal.value = true
            runCatching { localAudioProvider.scanLocalTracks() }
                .onSuccess { scanned ->
                    _localTracks.value = scanned
                    if (scanned.isNotEmpty() && queueState.value.currentTrack == null) {
                        playbackController.queueManager.setContext(
                            label = "Local Music",
                            uri = "local:library",
                            tracks = scanned,
                            startIndex = 0,
                        )
                    }
                }
            _isScanningLocal.value = false
        }
    }

    fun loadDemoQueueIfEmpty() {
        if (queueState.value.contextTracks.isEmpty()) {
            playbackController.queueManager.setContext(
                label = "Demo Deck",
                uri = "spotify:playlist:demo",
                tracks = sampleTracks,
                startIndex = 0,
            )
        }
    }

    fun playTracks(label: String, uri: String, tracks: List<Track>, startIndex: Int) {
        playbackController.playContext(label, uri, tracks, startIndex)
    }

    fun playOnce(track: Track) = playbackController.playOnce(track)

    fun togglePlayPause() = playbackController.togglePlayPause()

    fun next() = playbackController.next()

    fun previous() = playbackController.previous()

    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)

    fun toggleShuffle() = playbackController.setShuffleEnabled(!queueState.value.shuffleEnabled)

    fun setShuffleMode(mode: ShuffleMode) = playbackController.setShuffleMode(mode)

    fun cycleRepeatMode(): RepeatMode = playbackController.cycleRepeatMode()

    fun addToQueue(track: Track) = playbackController.addToQueue(track)

    fun playNext(track: Track) = playbackController.playNext(track)

    fun moveUpcoming(fromIndex: Int, toIndex: Int): Boolean =
        playbackController.moveUpcoming(fromIndex, toIndex)

    fun selectUpcoming(index: Int) = playbackController.selectUpcoming(index)

    fun removeUpcoming(source: UpcomingSource): Boolean = playbackController.removeUpcoming(source)

    fun clearUpcoming(): Boolean = playbackController.clearUpcoming()

    fun undo() = playbackController.undo()

    fun snoozeCurrentTrack(days: Int) {
        val current = queueState.value.currentTrack ?: return
        playbackController.snoozeTrack(current, days)
    }

    fun unsnoozeTrack(trackUri: String) = playbackController.unsnoozeTrack(trackUri)

    fun startSleepTimerMinutes(minutes: Int) = playbackController.startSleepTimerMinutes(minutes)

    fun startSleepTimerEndOfTrack() = playbackController.startSleepTimerEndOfTrack()

    fun cancelSleepTimer() = playbackController.cancelSleepTimer()

    fun setSleepFadeEnabled(enabled: Boolean) = playbackController.setSleepFadeEnabled(enabled)

    fun resumeSession(sessionId: Long) = playbackController.resumeSession(sessionId)

    fun clearError() = playbackController.clearError()

    // --- Equalizer & Device Audio Profile ---

    fun setEqEnabled(enabled: Boolean) = updateEq { it.copy(enabled = enabled) }

    fun setEqProMode(proMode: Boolean) = updateEq { it.copy(proMode = proMode) }

    fun setEqBandGain(bandIndex: Int, gainDb: Float) = updateEq { cfg ->
        val updated = cfg.gainsDb.toMutableList()
        if (bandIndex in updated.indices) {
            updated[bandIndex] = gainDb.coerceIn(-EqConfig.MAX_GAIN_DB, EqConfig.MAX_GAIN_DB)
        }
        profileCoordinator.updateEqPresetName(null)
        cfg.copy(gainsDb = updated)
    }

    fun setEqEffect(effect: EqEffect) = updateEq { it.copy(effect = effect) }

    fun applyEqPreset(preset: EqPreset) {
        val current = deviceProfile.value.eqConfig
        val updated = EqPresets.applyPreset(current, preset)
        profileCoordinator.updateEqConfig(updated)
        profileCoordinator.updateEqPresetName(preset.name)
    }

    fun setAutoPreamp(auto: Boolean) = updateEq { cfg ->
        cfg.copy(preampDb = if (auto) null else _autoPreampDb.value)
    }

    fun setManualPreamp(preampDb: Float) = updateEq { cfg ->
        cfg.copy(preampDb = preampDb.coerceIn(EqConfig.MIN_PREAMP_DB, EqConfig.MAX_PREAMP_DB))
    }

    fun setNormalization(enabled: Boolean, level: VolumeLevel) {
        profileCoordinator.updateNormalization(enabled, level)
    }

    fun setVolume(volume: Float) = profileCoordinator.updateVolume(volume)

    fun toggleMute() = profileCoordinator.toggleMute()

    fun updateTheme(transform: (MystifyThemeState) -> MystifyThemeState) {
        _themeState.update(transform)
    }

    private fun updateEq(transform: (EqConfig) -> EqConfig) {
        val next = transform(deviceProfile.value.eqConfig)
        profileCoordinator.updateEqConfig(next)
    }

    private fun sampleTrack(id: String, title: String, artist: String, durationMs: Long) = Track(
        uri = "spotify:track:$id",
        title = title,
        artists = listOf(ArtistRef(uri = "spotify:artist:$artist", name = artist)),
        artistNames = artist,
        durationMs = durationMs,
    )

    companion object {
        private const val SPECTRUM_FRAME_MS = 33L
    }
}
