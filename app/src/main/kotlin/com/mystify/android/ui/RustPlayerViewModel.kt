package com.mystify.android.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mystify.android.core.designsystem.theme.MystifyThemeState
import com.mystify.android.core.rust.MystifyAudioService
import com.mystify.android.core.rust.MystifyEngineHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uniffi.mystify_android.FfiCard
import uniffi.mystify_android.FfiDeviceCode
import uniffi.mystify_android.FfiDevicePollStatus
import uniffi.mystify_android.FfiEqConfig
import uniffi.mystify_android.FfiHomeData
import uniffi.mystify_android.FfiLibraryItem
import uniffi.mystify_android.FfiLyrics
import uniffi.mystify_android.FfiPlayerState
import uniffi.mystify_android.FfiSearchData
import uniffi.mystify_android.FfiShuffleMode
import uniffi.mystify_android.FfiTrack
import javax.inject.Inject

@HiltViewModel
class RustPlayerViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val engineHolder: MystifyEngineHolder,
) : ViewModel() {

    private val _themeState = MutableStateFlow(MystifyThemeState())
    val themeState: StateFlow<MystifyThemeState> = _themeState.asStateFlow()

    private val _playerState = MutableStateFlow<FfiPlayerState?>(null)
    val playerState: StateFlow<FfiPlayerState?> = _playerState.asStateFlow()

    private val _deviceCode = MutableStateFlow<FfiDeviceCode?>(null)
    val deviceCode: StateFlow<FfiDeviceCode?> = _deviceCode.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _home = MutableStateFlow<FfiHomeData?>(null)
    val home: StateFlow<FfiHomeData?> = _home.asStateFlow()

    private val _library = MutableStateFlow<List<FfiLibraryItem>>(emptyList())
    val library: StateFlow<List<FfiLibraryItem>> = _library.asStateFlow()

    private val _searchResults = MutableStateFlow<FfiSearchData?>(null)
    val searchResults: StateFlow<FfiSearchData?> = _searchResults.asStateFlow()

    private val _lyrics = MutableStateFlow<FfiLyrics?>(null)
    val lyrics: StateFlow<FfiLyrics?> = _lyrics.asStateFlow()

    private val _activeTracksTitle = MutableStateFlow<String?>(null)
    val activeTracksTitle: StateFlow<String?> = _activeTracksTitle.asStateFlow()

    private val _activeTracks = MutableStateFlow<List<FfiTrack>>(emptyList())
    val activeTracks: StateFlow<List<FfiTrack>> = _activeTracks.asStateFlow()

    private val _activeTracksUri = MutableStateFlow<String>("")
    val activeTracksUri: StateFlow<String> = _activeTracksUri.asStateFlow()

    private val _spectrumBars = MutableStateFlow(FloatArray(28))
    val spectrumBars: StateFlow<FloatArray> = _spectrumBars.asStateFlow()

    private val _eqEnabled = MutableStateFlow(false)
    val eqEnabled: StateFlow<Boolean> = _eqEnabled.asStateFlow()

    private val _eqGains = MutableStateFlow(List(12) { 0f })
    val eqGains: StateFlow<List<Float>> = _eqGains.asStateFlow()

    private val _shuffleMode = MutableStateFlow(FfiShuffleMode.RANDOM)
    val shuffleMode: StateFlow<FfiShuffleMode> = _shuffleMode.asStateFlow()

    private var pollJob: Job? = null
    private var loginJob: Job? = null
    private var spectrumJob: Job? = null
    private var lastLyricsUri: String? = null

    init {
        restoreIfAvailable()
    }

    private fun engine() = engineHolder.engine

    private fun restoreIfAvailable() {
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            runCatching {
                val eng = engine()
                if (eng.hasStoredSession()) {
                    _statusMessage.value = "Restoring Spotify session…"
                    eng.restoreSession()
                    startStatePolling()
                    refreshHomeAndLibrary()
                }
            }.onFailure { err ->
                _statusMessage.value = "Session restore failed: ${err.message}"
            }
            _isBusy.value = false
        }
    }

    fun startSpotifyLogin() {
        loginJob?.cancel()
        loginJob = viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            _statusMessage.value = "Requesting Spotify device code…"
            runCatching {
                val code = engine().startDeviceLogin()
                _deviceCode.value = code
                _statusMessage.value = "Approve code ${code.userCode} in your browser"
                _isBusy.value = false

                var waitMs = code.interval.toLong().coerceIn(2L, 30L) * 1000L
                val deadlineMs = System.currentTimeMillis() + code.expiresIn.toLong().coerceAtLeast(60L) * 1000L

                while (System.currentTimeMillis() < deadlineMs) {
                    delay(waitMs)
                    when (engine().pollDeviceLogin(code.deviceCode)) {
                        FfiDevicePollStatus.PENDING -> Unit
                        FfiDevicePollStatus.SLOW_DOWN -> waitMs += 5_000L
                        FfiDevicePollStatus.EXPIRED -> {
                            _statusMessage.value = "Device code expired. Try again."
                            _deviceCode.value = null
                            return@runCatching
                        }
                        FfiDevicePollStatus.DENIED -> {
                            _statusMessage.value = "Sign-in was denied."
                            _deviceCode.value = null
                            return@runCatching
                        }
                        FfiDevicePollStatus.APPROVED -> {
                            _deviceCode.value = null
                            _statusMessage.value = null
                            startStatePolling()
                            refreshHomeAndLibrary()
                            return@runCatching
                        }
                    }
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Login error"
                _isBusy.value = false
            }
        }
    }

    fun logout() {
        loginJob?.cancel()
        pollJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine().logout() }
            MystifyAudioService.stop(appContext)
            _playerState.value = null
            _home.value = null
            _library.value = emptyList()
            _searchResults.value = null
            _activeTracks.value = emptyList()
            _activeTracksTitle.value = null
            _lyrics.value = null
            lastLyricsUri = null
        }
    }

    fun refreshHomeAndLibrary() {
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            runCatching {
                _home.value = engine().loadHome()
                _library.value = engine().loadLibrary()
            }.onFailure { err ->
                _statusMessage.value = err.message
            }
            _isBusy.value = false
        }
    }

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            runCatching {
                _searchResults.value = engine().search(trimmed)
            }.onFailure { err ->
                _statusMessage.value = err.message
            }
            _isBusy.value = false
        }
    }

    fun openCard(card: FfiCard) {
        val track = card.track
        if (card.kind == "track" && track != null) {
            playTracks(card.title, card.uri, listOf(track), 0)
            return
        }
        openUri(card.uri, card.title)
    }

    fun openUri(uri: String, fallbackTitle: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            runCatching {
                when {
                    uri.contains("collection") || fallbackTitle.equals("Liked Songs", ignoreCase = true) -> {
                        val page = engine().loadLikedSongs()
                        _activeTracksTitle.value = page.title.ifBlank { "Liked Songs" }
                        _activeTracksUri.value = page.uri
                        _activeTracks.value = page.tracks
                    }
                    uri.startsWith("spotify:playlist:") -> {
                        val page = engine().loadPlaylist(uri)
                        _activeTracksTitle.value = page.title.ifBlank { fallbackTitle }
                        _activeTracksUri.value = page.uri
                        _activeTracks.value = page.tracks
                    }
                    uri.startsWith("spotify:album:") -> {
                        val page = engine().loadAlbum(uri)
                        _activeTracksTitle.value = page.title.ifBlank { fallbackTitle }
                        _activeTracksUri.value = page.uri
                        _activeTracks.value = page.tracks
                    }
                    uri.startsWith("spotify:artist:") -> {
                        val page = engine().loadArtist(uri)
                        _activeTracksTitle.value = page.name.ifBlank { fallbackTitle }
                        _activeTracksUri.value = page.uri
                        _activeTracks.value = page.topTracks
                    }
                    else -> {
                        _statusMessage.value = "Unsupported item: $uri"
                    }
                }
            }.onFailure { err ->
                _statusMessage.value = err.message
            }
            _isBusy.value = false
        }
    }

    fun closeActiveTracks() {
        _activeTracksTitle.value = null
        _activeTracks.value = emptyList()
    }

    fun playTracks(label: String, uri: String, tracks: List<FfiTrack>, startIndex: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val track = tracks.getOrNull(startIndex)
            if (track != null) {
                MystifyAudioService.startOrUpdate(appContext, track.title, track.artistNames)
            }
            runCatching {
                engine().playContext(label, uri, tracks, startIndex.toUInt())
            }.onFailure { err ->
                _statusMessage.value = err.message
            }
        }
    }

    fun togglePause() = runEngine { it.togglePause() }
    fun next() = runEngine { it.next() }
    fun previous() = runEngine { it.previous() }
    fun seekMs(ms: Long) = runEngine { it.seekMs(ms.coerceAtLeast(0L).toULong()) }
    fun toggleShuffle() = runEngine { eng ->
        val cur = _playerState.value?.shuffle ?: false
        eng.setShuffle(!cur)
    }

    fun setShuffleMode(mode: FfiShuffleMode) {
        _shuffleMode.value = mode
        runEngine { it.setShuffleMode(mode) }
    }

    fun cycleRepeat() = runEngine { it.cycleRepeat() }
    fun setVolume(volume: Float) = runEngine { it.setVolume(volume.coerceIn(0f, 1f)) }
    fun undo() = runEngine { it.undo() }

    fun setEqEnabled(enabled: Boolean) {
        _eqEnabled.value = enabled
        pushEqConfig()
    }

    fun setEqBandGain(index: Int, gainDb: Float) {
        _eqGains.update { list ->
            list.toMutableList().also { if (index in it.indices) it[index] = gainDb }
        }
        pushEqConfig()
    }

    fun setSpectrumVisible(visible: Boolean) {
        if (!visible) {
            spectrumJob?.cancel()
            spectrumJob = null
            return
        }
        if (spectrumJob != null) return
        spectrumJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                val bars = runCatching { engine().readSpectrumBars(28u) }.getOrNull()
                if (bars != null) _spectrumBars.value = bars.toFloatArray()
                delay(40L)
            }
        }
    }

    fun loadLyricsForCurrent() {
        val uri = _playerState.value?.nowPlaying?.uri ?: return
        if (uri == lastLyricsUri && _lyrics.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            lastLyricsUri = uri
            runCatching {
                _lyrics.value = engine().loadLyrics(uri, includeRomanization = true)
            }.onFailure { err ->
                _statusMessage.value = err.message
            }
        }
    }

    fun updateTheme(transform: (MystifyThemeState) -> MystifyThemeState) {
        _themeState.update(transform)
    }

    fun clearStatus() {
        _statusMessage.value = null
    }

    private fun pushEqConfig() {
        val cfg = FfiEqConfig(
            enabled = _eqEnabled.value,
            gainsDb = _eqGains.value,
            preampDb = null,
            effectIndex = 0u,
        )
        runEngine { it.configureEq(cfg) }
    }

    private fun runEngine(block: (uniffi.mystify_android.MystifyEngine) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { block(engine()) }
                .onFailure { err -> _statusMessage.value = err.message }
        }
    }

    private fun startStatePolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val state = runCatching { engine().getPlayerState() }.getOrNull()
                if (state != null) {
                    _playerState.value = state
                    val cur = state.nowPlaying
                    if (cur != null && cur.uri != lastLyricsUri) {
                        _lyrics.value = null
                    }
                }
                delay(250L)
            }
        }
    }
}
