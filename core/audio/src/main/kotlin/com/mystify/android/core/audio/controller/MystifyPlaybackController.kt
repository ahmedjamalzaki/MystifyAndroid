package com.mystify.android.core.audio.controller

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.mystify.android.core.audio.device.DeviceAudioProfileCoordinator
import com.mystify.android.core.audio.dsp.MystifyAudioProcessor
import com.mystify.android.core.domain.audio.AudioStreamProvider
import com.mystify.android.core.domain.audio.ResolvedAudioSource
import com.mystify.android.core.domain.queue.QueueManager
import com.mystify.android.core.domain.queue.QueueState
import com.mystify.android.core.domain.queue.TrackTransition
import com.mystify.android.core.domain.repository.ListeningHistoryRepository
import com.mystify.android.core.domain.repository.SessionRepository
import com.mystify.android.core.domain.repository.SnoozeRepository
import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.RepeatMode
import com.mystify.android.core.model.SavedSessionSnapshot
import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.core.model.SnoozedTrack
import com.mystify.android.core.model.Track
import com.mystify.android.core.model.UpcomingSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class PlaybackUiState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sleepFadeGain: Float = 1f,
    val lastError: String? = null,
    val activeDeviceProfile: DeviceAudioProfile? = null,
)

/**
 * Orchestrates [QueueManager], [AudioStreamProvider], [MystifyAudioProcessor],
 * [DeviceAudioProfileCoordinator], Room persistence (`SnoozeRepository`, `SessionRepository`,
 * `ListeningHistoryRepository`), and the attached Media3 [ExoPlayer].
 */
@OptIn(UnstableApi::class)
@Singleton
class MystifyPlaybackController @Inject constructor(
    private val streamProvider: AudioStreamProvider,
    private val audioProcessor: MystifyAudioProcessor,
    private val profileCoordinator: DeviceAudioProfileCoordinator,
    private val snoozeRepository: SnoozeRepository,
    private val sessionRepository: SessionRepository,
    private val listeningHistoryRepository: ListeningHistoryRepository,
) {
    val queueManager = QueueManager()
    val queueState: StateFlow<QueueState> = queueManager.state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackUiState = MutableStateFlow(
        PlaybackUiState(activeDeviceProfile = profileCoordinator.currentProfile.value),
    )
    val playbackUiState: StateFlow<PlaybackUiState> = _playbackUiState.asStateFlow()

    private val _savedSessions = MutableStateFlow<List<SavedSessionSnapshot>>(emptyList())
    val savedSessions: StateFlow<List<SavedSessionSnapshot>> = _savedSessions.asStateFlow()

    private val _activeSnoozes = MutableStateFlow<List<SnoozedTrack>>(emptyList())
    val activeSnoozes: StateFlow<List<SnoozedTrack>> = _activeSnoozes.asStateFlow()

    private var player: ExoPlayer? = null
    private var accountKey: String = DEFAULT_ACCOUNT_KEY
    private var accountObserversJob: Job? = null
    private var profileObserverJob: Job? = null
    private var tickerJob: Job? = null
    private var volumeObserverJob: Job? = null
    private var pendingSeekMs: Long? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playbackUiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _playbackUiState.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = player?.duration?.takeIf { d -> d > 0L } ?: it.durationMs,
                )
            }
            if (playbackState == Player.STATE_READY) {
                pendingSeekMs?.let { seekPos ->
                    pendingSeekMs = null
                    player?.seekTo(seekPos)
                }
            }
            if (playbackState == Player.STATE_ENDED) {
                scope.launch {
                    val recent = fetchRecentUrisIfNeeded()
                    val transition = queueManager.nextTrack(auto = true, recentUris = recent)
                    applyTransition(transition)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _playbackUiState.update {
                it.copy(lastError = error.localizedMessage ?: "Playback error")
            }
        }
    }

    init {
        setAccountKey(DEFAULT_ACCOUNT_KEY)
        profileObserverJob = scope.launch {
            profileCoordinator.currentProfile.collect { profile ->
                _playbackUiState.update { it.copy(activeDeviceProfile = profile) }
            }
        }
    }

    fun setAccountKey(newAccountKey: String) {
        accountKey = newAccountKey.ifBlank { DEFAULT_ACCOUNT_KEY }
        accountObserversJob?.cancel()
        accountObserversJob = scope.launch {
            launch {
                snoozeRepository.purgeExpired()
                snoozeRepository.observeActiveSnoozes(accountKey).collect { snoozes ->
                    _activeSnoozes.value = snoozes
                    val uris = snoozes.mapTo(HashSet()) { it.trackUri }
                    val transition = queueManager.updateSnoozedUris(
                        activeSnoozedUris = uris,
                        isCurrentlyPlaying = player?.isPlaying == true,
                    )
                    applyTransition(transition)
                }
            }
            launch {
                sessionRepository.observeSavedSessions(accountKey).collect { sessions ->
                    _savedSessions.value = sessions
                }
            }
        }
    }

    fun attachPlayer(exoPlayer: ExoPlayer) {
        detachPlayer()
        player = exoPlayer
        exoPlayer.addListener(playerListener)
        volumeObserverJob = scope.launch {
            profileCoordinator.targetVolume.collect { sliderValue ->
                exoPlayer.volume = DeviceAudioProfileCoordinator.perceptualVolume(sliderValue)
                    .coerceIn(0f, 1f)
            }
        }
        startTicker()
    }

    fun detachPlayer() {
        tickerJob?.cancel()
        tickerJob = null
        volumeObserverJob?.cancel()
        volumeObserverJob = null
        player?.removeListener(playerListener)
        player = null
    }

    fun playContext(
        label: String,
        uri: String,
        tracks: List<Track>,
        startIndex: Int = 0,
    ) {
        scope.launch {
            val recent = withContext(Dispatchers.IO) {
                listeningHistoryRepository.getRecentTrackUris(accountKey)
            }
            val currentPos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
            val (transition, outgoingSession) = queueManager.setContext(
                label = label,
                uri = uri,
                tracks = tracks,
                startIndex = startIndex,
                currentPositionMs = currentPos,
                accountKey = accountKey,
                recentUris = recent,
            )
            outgoingSession?.let { saveSessionAsync(it) }
            applyTransition(transition)
        }
    }

    fun playOnce(track: Track, clipStartMs: Long? = null) {
        scope.launch {
            val p = player
            val transition = queueManager.playOnce(
                track = track,
                currentPositionMs = p?.currentPosition?.coerceAtLeast(0L) ?: 0L,
                isCurrentlyPaused = p?.isPlaying != true,
                clipStartMs = clipStartMs,
            )
            applyTransition(transition)
        }
    }

    fun next() {
        scope.launch {
            val recent = fetchRecentUrisIfNeeded()
            val transition = queueManager.nextTrack(auto = false, recentUris = recent)
            applyTransition(transition)
        }
    }

    fun previous() {
        val p = player
        if (p != null && p.currentPosition > RESTART_THRESHOLD_MS) {
            p.seekTo(0L)
            return
        }
        scope.launch {
            applyTransition(queueManager.previousTrack())
        }
    }

    fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        player?.seekTo(safePos)
        _playbackUiState.update { it.copy(positionMs = safePos) }
    }

    fun addToQueue(track: Track) = queueManager.addToQueue(track)

    fun playNext(track: Track) = queueManager.playNext(track)

    fun moveUpcoming(fromIndex: Int, toIndex: Int): Boolean =
        queueManager.moveUpcoming(fromIndex, toIndex)

    fun selectUpcoming(upcomingIndex: Int) {
        scope.launch {
            applyTransition(queueManager.selectUpcoming(upcomingIndex))
        }
    }

    fun removeUpcoming(source: UpcomingSource): Boolean = queueManager.removeUpcoming(source)

    fun clearUserQueue(): Boolean = queueManager.clearUserQueue()

    fun clearUpcoming(): Boolean = queueManager.clearAllUpcoming()

    fun undo() {
        scope.launch {
            applyTransition(queueManager.undo())
        }
    }

    fun snoozeTrack(track: Track, days: Int) {
        scope.launch(Dispatchers.IO) {
            snoozeRepository.snoozeTrack(accountKey, track, days)
        }
    }

    fun unsnoozeTrack(trackUri: String) {
        scope.launch(Dispatchers.IO) {
            snoozeRepository.unsnoozeTrack(accountKey, trackUri)
        }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        scope.launch {
            val recent = if (enabled && queueState.value.shuffleMode == ShuffleMode.FRESH) {
                withContext(Dispatchers.IO) { listeningHistoryRepository.getRecentTrackUris(accountKey) }
            } else {
                emptyList()
            }
            queueManager.setShuffleEnabled(enabled, recentUris = recent)
        }
    }

    fun setShuffleMode(mode: ShuffleMode) {
        scope.launch {
            val recent = if (mode == ShuffleMode.FRESH) {
                withContext(Dispatchers.IO) { listeningHistoryRepository.getRecentTrackUris(accountKey) }
            } else {
                emptyList()
            }
            queueManager.setShuffleMode(mode, recentUris = recent)
        }
    }

    fun setRepeatMode(mode: RepeatMode) = queueManager.setRepeatMode(mode)

    fun cycleRepeatMode(): RepeatMode = queueManager.cycleRepeatMode()

    fun resumeSession(sessionId: Long) {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                sessionRepository.getSession(sessionId)
            } ?: return@launch
            val currentPos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
            val (transition, outgoing) = queueManager.restoreSession(
                snapshot = snapshot,
                currentAccountKey = accountKey,
                currentPositionMs = currentPos,
            )
            withContext(Dispatchers.IO) {
                sessionRepository.deleteSession(sessionId)
                outgoing?.let { sessionRepository.saveSession(accountKey, it) }
            }
            applyTransition(transition)
        }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        queueManager.startSleepTimerMinutes(minutes)
        evaluateSleepTick()
    }

    fun startSleepTimerEndOfTrack() {
        queueManager.startSleepTimerEndOfTrack()
        evaluateSleepTick()
    }

    fun cancelSleepTimer() {
        queueManager.cancelSleepTimer()
        audioProcessor.setSleepFadeGain(1f)
        _playbackUiState.update { it.copy(sleepFadeGain = 1f) }
    }

    fun setSleepFadeEnabled(enabled: Boolean) {
        queueManager.setSleepFadeEnabled(enabled)
        evaluateSleepTick()
    }

    fun clearError() {
        _playbackUiState.update { it.copy(lastError = null) }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                val p = player
                if (p != null) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.takeIf { it > 0L } ?: 0L
                    _playbackUiState.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = if (dur > 0L) dur else it.durationMs,
                        )
                    }
                    evaluateSleepTick()
                }
                queueManager.refreshUndoExpiration()
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun evaluateSleepTick() {
        val p = player
        val pos = p?.currentPosition?.coerceAtLeast(0L) ?: _playbackUiState.value.positionMs
        val dur = p?.duration?.takeIf { it > 0L } ?: _playbackUiState.value.durationMs
        val eval = queueManager.evaluateSleepTimer(pos, dur)
        audioProcessor.setSleepFadeGain(eval.fadeGain)
        _playbackUiState.update { it.copy(sleepFadeGain = eval.fadeGain) }
        if (eval.shouldPauseNow) {
            p?.pause()
            audioProcessor.setSleepFadeGain(1f)
            _playbackUiState.update { it.copy(sleepFadeGain = 1f) }
        }
    }

    private suspend fun applyTransition(transition: TrackTransition) {
        val p = player ?: return
        when (transition) {
            TrackTransition.NoChange -> Unit
            TrackTransition.StopOrPause -> {
                p.pause()
                audioProcessor.setSleepFadeGain(1f)
            }
            is TrackTransition.Play -> {
                val resolved = withContext(Dispatchers.IO) {
                    streamProvider.resolve(transition.track)
                }
                resolved.onSuccess { source ->
                    val mediaItem = buildMediaItem(transition.track, source)
                    if (mediaItem == null) {
                        _playbackUiState.update {
                            it.copy(lastError = "Track requires Spotify App Remote playback")
                        }
                        return@onSuccess
                    }
                    pendingSeekMs = transition.startPositionMs.takeIf { it > 0L }
                    _playbackUiState.update {
                        it.copy(
                            lastError = null,
                            positionMs = transition.startPositionMs,
                            durationMs = transition.track.durationMs,
                        )
                    }
                    p.setMediaItem(mediaItem)
                    p.prepare()
                    if (transition.startPaused) p.pause() else p.play()
                }.onFailure { err ->
                    _playbackUiState.update {
                        it.copy(lastError = err.message ?: "Unable to resolve audio source")
                    }
                }
            }
        }
    }

    private fun buildMediaItem(track: Track, source: ResolvedAudioSource): MediaItem? {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.displayArtists)
            .setAlbumTitle(track.album?.name)
            .setArtworkUri(track.album?.coverUrl?.let(Uri::parse))
            .build()

        return when (source) {
            is ResolvedAudioSource.LocalFile -> MediaItem.Builder()
                .setMediaId(track.uri)
                .setUri(Uri.parse(source.contentUri))
                .setMimeType(source.mimeType)
                .setMediaMetadata(metadata)
                .build()

            is ResolvedAudioSource.DirectStream -> MediaItem.Builder()
                .setMediaId(track.uri)
                .setUri(Uri.parse(source.url))
                .setMediaMetadata(metadata)
                .build()

            is ResolvedAudioSource.PreviewClip -> MediaItem.Builder()
                .setMediaId(track.uri)
                .setUri(Uri.parse(source.url))
                .setMediaMetadata(metadata)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(source.startMs.coerceAtLeast(0L))
                        .setEndPositionMs((source.startMs + source.durationMs).coerceAtLeast(0L))
                        .build(),
                )
                .build()

            is ResolvedAudioSource.ExternalAppRemote -> null
        }
    }

    private suspend fun fetchRecentUrisIfNeeded(): List<String> =
        if (queueState.value.shuffleMode == ShuffleMode.FRESH) {
            withContext(Dispatchers.IO) {
                listeningHistoryRepository.getRecentTrackUris(accountKey)
            }
        } else {
            emptyList()
        }

    private fun saveSessionAsync(snapshot: SavedSessionSnapshot) {
        scope.launch(Dispatchers.IO) {
            sessionRepository.saveSession(accountKey, snapshot)
        }
    }

    companion object {
        const val DEFAULT_ACCOUNT_KEY = "local"
        private const val RESTART_THRESHOLD_MS = 3_000L
        private const val TICK_INTERVAL_MS = 250L
    }
}
