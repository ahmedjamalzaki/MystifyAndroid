package com.mystify.android.core.domain.queue

import com.mystify.android.core.domain.shuffle.ShuffleEngine
import com.mystify.android.core.model.RepeatMode
import com.mystify.android.core.model.SavedSessionSnapshot
import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.core.model.Track
import com.mystify.android.core.model.UpcomingItem
import com.mystify.android.core.model.UpcomingSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Saved position when interrupting playback with Play Once (or a Quick Discover clip).
 */
data class ReturnPoint(
    val track: Track?,
    val positionMs: Long,
    val wasPaused: Boolean,
    val isClip: Boolean = false,
)

/**
 * Outcome returned to the audio controller whenever queue state triggers a playback change.
 */
sealed interface TrackTransition {
    data class Play(
        val track: Track,
        val startPositionMs: Long = 0L,
        val startPaused: Boolean = false,
        val isFromContext: Boolean = true,
        val isPlayOnce: Boolean = false,
        val isClip: Boolean = false,
    ) : TrackTransition

    data object StopOrPause : TrackTransition
    data object NoChange : TrackTransition
}

/**
 * Immutable UI/service snapshot of the three-tier queue and playback preferences.
 */
data class QueueState(
    val currentTrack: Track? = null,
    val contextLabel: String = "",
    val contextUri: String = "",
    val contextTracks: List<Track> = emptyList(),
    val contextIndex: Int = 0,
    val upcoming: List<UpcomingItem> = emptyList(),
    val totalUpcomingCount: Int = 0,
    val totalUpcomingDurationMs: Long = 0L,
    val userQueueCount: Int = 0,
    val shuffleEnabled: Boolean = false,
    val shuffleMode: ShuffleMode = ShuffleMode.RANDOM,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val autoAdvance: Boolean = true,
    val gapless: Boolean = true,
    val crossfadeMs: Long = 0L,
    val smartCrossfade: Boolean = true,
    val isPlayOnceActive: Boolean = false,
    val isClipActive: Boolean = false,
    val isFromContext: Boolean = true,
    val canUndo: Boolean = false,
    val undoLabel: String? = null,
    val undoExpiresAtMs: Long? = null,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
    val sleepFadeEnabled: Boolean = true,
    val snoozedUris: Set<String> = emptySet(),
    val blockedArtistUris: Set<String> = emptySet(),
    val revision: Long = 0L,
)

/**
 * Pure Kotlin, thread-safe three-tier queue state machine porting Mystify Rust's
 * `QueueModel`, `Listening`, `Sessions`, `PlayOnce`, `Snooze`, and 30-second `Undo`.
 *
 * Tiers (priority order):
 * 1. `upNext`: explicit user queue
 * 2. `contextTracks`: active album / playlist / collection (respecting `shuffleOrder` & `repeatMode`)
 * 3. `autoplayTracks`: deduplicated continuation tracks
 */
class QueueManager(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    // Three-tier queue storage
    private var contextTracks: MutableList<Track> = ArrayList()
    private var contextLabel: String = ""
    private var contextUri: String = ""
    private var contextIndex: Int = 0
    private var upNext: MutableList<Track> = ArrayList()
    private var autoplayTracks: MutableList<Track> = ArrayList()
    private var autoplayNext: Int = 0
    private var autoplayCurrent: Int? = null
    private var seenUris: MutableSet<String> = HashSet()

    // Shuffle / repeat / transition preferences
    private var shuffleEnabled: Boolean = false
    private var shuffleMode: ShuffleMode = ShuffleMode.RANDOM
    private var shuffleOrder: MutableList<Int> = ArrayList()
    private var shufflePos: Int = 0
    private val shuffleByPlaylist: MutableMap<String, Boolean> = HashMap()
    private var repeatMode: RepeatMode = RepeatMode.OFF
    private var autoAdvance: Boolean = true
    private var gapless: Boolean = true
    private var crossfadeMs: Long = 0L
    private var smartCrossfade: Boolean = true

    // Listening filters & history
    private var isManual: Boolean = false
    private var snoozedUris: Set<String> = emptySet()
    private var blockedArtistUris: Set<String> = emptySet()
    private val playedHistory: ArrayDeque<PlayedEntry> = ArrayDeque()
    private var audible: PlayedEntry? = null

    // Play Once / Clip return point & 30-second Undo
    private var playOnceReturnPoint: ReturnPoint? = null
    private var playOnceTrack: Track? = null
    private var pendingUndo: TimedUndo? = null

    // Sleep timer
    private var sleepTimer: SleepTimerState = SleepTimerState.Off
    private var sleepFadeEnabled: Boolean = true

    private var revision: Long = 0L

    private val _state = MutableStateFlow(QueueState())
    val state: StateFlow<QueueState> = _state.asStateFlow()

    /**
     * Replaces the playing context and returns:
     * - `first`: the [TrackTransition] to execute
     * - `second`: the outgoing context's [SavedSessionSnapshot] to persist (if any)
     */
    fun setContext(
        label: String,
        uri: String,
        tracks: List<Track>,
        startIndex: Int = 0,
        currentPositionMs: Long = 0L,
        accountKey: String = "",
        recentUris: List<String> = emptyList(),
        seed: Long = ShuffleEngine.defaultSeed(startIndex),
    ): Pair<TrackTransition, SavedSessionSnapshot?> = synchronized(lock) {
        if (tracks.isEmpty()) return TrackTransition.NoChange to null

        val outgoingSnapshot = leaveContextInternal(accountKey, currentPositionMs)
        replaceContextInternal(label, uri, tracks, startIndex)
        val eligibleIndex = findFirstEligibleContextIndex(contextIndex)
            ?: return run {
                publishLocked()
                TrackTransition.StopOrPause to outgoingSnapshot
            }
        contextIndex = eligibleIndex
        resetShuffleInternal(contextIndex, recentUris, seed)

        val selected = contextTracks[contextIndex]
        markStartedLocked(selected, isOnce = false)
        publishLocked()
        TrackTransition.Play(
            track = selected,
            startPositionMs = 0L,
            isFromContext = true,
        ) to outgoingSnapshot
    }

    /**
     * Appends autoplay continuation tracks, skipping empty URIs, blocked/snoozed tracks,
     * and duplicates already seen in this context.
     */
    fun appendAutoplay(tracks: List<Track>): Int = synchronized(lock) {
        var added = 0
        for (track in tracks) {
            if (track.uri.isEmpty() || isBlockedLocked(track) || !seenUris.add(track.uri)) {
                continue
            }
            autoplayTracks.add(track)
            added++
        }
        if (added > 0) publishLocked()
        added
    }

    fun setBlockedArtists(artistUris: Set<String>) = synchronized(lock) {
        blockedArtistUris = artistUris.filter { it.isNotEmpty() }.toSet()
        publishLocked()
    }

    fun setShuffleEnabled(
        enabled: Boolean,
        recentUris: List<String> = emptyList(),
        seed: Long = ShuffleEngine.defaultSeed(contextIndex),
    ) = synchronized(lock) {
        rememberShuffleForUri(contextUri, enabled)
        if (shuffleEnabled == enabled) return
        shuffleEnabled = enabled
        resetShuffleInternal(contextIndex, recentUris, seed)
        publishLocked()
    }

    fun toggleShuffle(
        recentUris: List<String> = emptyList(),
        seed: Long = ShuffleEngine.defaultSeed(contextIndex),
    ) = setShuffleEnabled(!shuffleEnabled, recentUris, seed)

    /**
     * Live non-interrupting shuffle mode switch: keeps played prefix and currently playing
     * track untouched, reordering only the unplayed tail via [ShuffleEngine.reorderUpcoming].
     */
    fun setShuffleMode(
        mode: ShuffleMode,
        recentUris: List<String> = emptyList(),
        seed: Long = ShuffleEngine.defaultSeed(shufflePos),
    ) = synchronized(lock) {
        shuffleMode = mode
        if (shuffleEnabled && contextTracks.isNotEmpty()) {
            if (shuffleOrder.size != contextTracks.size) {
                resetShuffleInternal(contextIndex, recentUris, seed)
            } else {
                val reordered = ShuffleEngine.reorderUpcoming(
                    tracks = contextTracks,
                    currentOrder = shuffleOrder,
                    currentShufflePos = shufflePos,
                    mode = mode,
                    recentUris = recentUris,
                    seed = seed,
                )
                shuffleOrder.clear()
                shuffleOrder.addAll(reordered)
            }
        }
        publishLocked()
    }

    fun setRepeatMode(mode: RepeatMode) = synchronized(lock) {
        repeatMode = mode
        publishLocked()
    }

    fun cycleRepeatMode(): RepeatMode = synchronized(lock) {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.CONTEXT
            RepeatMode.CONTEXT -> RepeatMode.TRACK
            RepeatMode.TRACK -> RepeatMode.OFF
        }
        publishLocked()
        repeatMode
    }

    fun setTransitions(
        gapless: Boolean,
        crossfadeMs: Long,
        smartCrossfade: Boolean,
    ) = synchronized(lock) {
        this.gapless = gapless
        this.crossfadeMs = crossfadeMs.coerceIn(0L, ShuffleEngine.MAX_CROSSFADE_MS)
        this.smartCrossfade = smartCrossfade
        publishLocked()
    }

    fun addToQueue(track: Track) = synchronized(lock) {
        upNext.add(track)
        publishLocked()
    }

    fun playNext(track: Track) = synchronized(lock) {
        upNext.add(0, track)
        publishLocked()
    }

    /**
     * Reorders an item within the visible upcoming list (Drag & Drop).
     * Mirrors Rust `QueueModel::move_upcoming`: moves are allowed within the same tier.
     */
    fun moveUpcoming(fromIndex: Int, toIndex: Int): Boolean = synchronized(lock) {
        if (fromIndex == toIndex) return false
        val all = buildUpcomingRefs()
        val fromSource = all.getOrNull(fromIndex)?.source ?: return false
        val toSource = all.getOrNull(toIndex)?.source ?: return false

        val moved = when {
            fromSource is UpcomingSource.UserQueue && toSource is UpcomingSource.UserQueue -> {
                val fi = fromSource.index
                val ti = toSource.index
                if (fi !in upNext.indices || ti !in upNext.indices) return false
                val item = upNext.removeAt(fi)
                upNext.add(ti, item)
                true
            }

            fromSource is UpcomingSource.Context && toSource is UpcomingSource.Context -> {
                val fi = fromSource.index
                val ti = toSource.index
                if (fi == ti) return false
                if (shuffleEnabled && shuffleOrder.size == contextTracks.size) {
                    val fp = shuffleOrder.indexOf(fi)
                    val tp = shuffleOrder.indexOf(ti)
                    if (fp <= shufflePos || tp <= shufflePos) return false
                    val idx = shuffleOrder.removeAt(fp)
                    shuffleOrder.add(tp, idx)
                    true
                } else {
                    if (
                        fi !in contextTracks.indices ||
                        ti !in contextTracks.indices ||
                        fi == contextIndex ||
                        ti == contextIndex
                    ) {
                        return false
                    }
                    val item = contextTracks.removeAt(fi)
                    contextTracks.add(ti, item)
                    var c = contextIndex
                    if (fi < c) c--
                    if (ti <= c) c++
                    contextIndex = c.coerceIn(0, contextTracks.lastIndex)
                    true
                }
            }

            fromSource is UpcomingSource.Autoplay && toSource is UpcomingSource.Autoplay -> {
                val fi = fromSource.index
                val ti = toSource.index
                if (
                    fi !in autoplayTracks.indices ||
                    ti !in autoplayTracks.indices ||
                    fi == ti ||
                    autoplayCurrent == fi ||
                    autoplayCurrent == ti
                ) {
                    return false
                }
                val item = autoplayTracks.removeAt(fi)
                autoplayTracks.add(ti, item)
                autoplayCurrent?.let { cur ->
                    var c = cur
                    if (fi < c) c--
                    if (ti <= c) c++
                    autoplayCurrent = c
                }
                true
            }

            else -> false
        }

        if (moved) publishLocked()
        moved
    }

    fun selectUpcoming(upcomingIndex: Int): TrackTransition = synchronized(lock) {
        val target = buildUpcomingRefs().getOrNull(upcomingIndex) ?: return TrackTransition.NoChange
        val track = selectSourceInternal(target.source) ?: return TrackTransition.NoChange
        playOnceReturnPoint = null
        playOnceTrack = null
        markStartedLocked(track, isOnce = false)
        publishLocked()
        TrackTransition.Play(
            track = track,
            startPositionMs = 0L,
            isFromContext = isFromContextLocked(),
        )
    }

    fun removeUpcoming(source: UpcomingSource): Boolean = synchronized(lock) {
        when (source) {
            is UpcomingSource.UserQueue -> {
                val idx = source.index
                if (idx !in upNext.indices) return false
                val removed = upNext.removeAt(idx)
                setUndoLocked(
                    label = "Removed \"${removed.title}\" from queue",
                    action = UndoAction.UserQueueRemoved(idx, listOf(removed)),
                )
                publishLocked()
                true
            }

            is UpcomingSource.Context -> {
                val snap = captureQueueSnapshotLocked()
                if (!removeContextUpcomingInternal(source.index)) return false
                setUndoLocked(
                    label = "Removed track from queue",
                    action = UndoAction.FullQueueSnapshot(snap),
                )
                publishLocked()
                true
            }

            is UpcomingSource.Autoplay -> {
                val snap = captureQueueSnapshotLocked()
                if (!removeAutoplayInternal(source.index)) return false
                setUndoLocked(
                    label = "Removed autoplay track",
                    action = UndoAction.FullQueueSnapshot(snap),
                )
                publishLocked()
                true
            }
        }
    }

    fun clearUserQueue(): Boolean = synchronized(lock) {
        if (upNext.isEmpty()) return false
        val removed = upNext.toList()
        upNext.clear()
        setUndoLocked(
            label = "Cleared ${removed.size} queued tracks",
            action = UndoAction.UserQueueRemoved(0, removed),
        )
        publishLocked()
        true
    }

    fun clearContextUpcoming(): Boolean = synchronized(lock) {
        val snap = captureQueueSnapshotLocked()
        if (!clearContextUpcomingInternal()) return false
        setUndoLocked(
            label = "Cleared upcoming tracks",
            action = UndoAction.FullQueueSnapshot(snap),
        )
        publishLocked()
        true
    }

    fun clearAutoplay(): Boolean = synchronized(lock) {
        val snap = captureQueueSnapshotLocked()
        if (!clearAutoplayInternal()) return false
        setUndoLocked(
            label = "Cleared autoplay tracks",
            action = UndoAction.FullQueueSnapshot(snap),
        )
        publishLocked()
        true
    }

    fun clearAllUpcoming(): Boolean = synchronized(lock) {
        val snap = captureQueueSnapshotLocked()
        var changed = upNext.isNotEmpty()
        upNext.clear()
        changed = clearContextUpcomingInternal() || changed
        changed = clearAutoplayInternal() || changed
        if (!changed) return false
        setUndoLocked(
            label = "Cleared queue",
            action = UndoAction.FullQueueSnapshot(snap),
        )
        publishLocked()
        true
    }

    /**
     * Plays a single track once and saves the current track/position/pause state so playback
     * returns automatically once the one-off track finishes.
     */
    fun playOnce(
        track: Track,
        currentPositionMs: Long,
        isCurrentlyPaused: Boolean,
        clipStartMs: Long? = null,
    ): TrackTransition = synchronized(lock) {
        if (!track.playable || isBlockedLocked(track)) return TrackTransition.NoChange
        pendingUndo = null
        val existingReturn = playOnceReturnPoint
        val returnPoint = if (existingReturn != null) {
            existingReturn.copy(isClip = clipStartMs != null)
        } else {
            ReturnPoint(
                track = currentTrackLocked(),
                positionMs = currentPositionMs.coerceAtLeast(0L),
                wasPaused = isCurrentlyPaused,
                isClip = clipStartMs != null,
            )
        }
        playOnceReturnPoint = returnPoint
        playOnceTrack = track
        markStartedLocked(track, isOnce = true)
        publishLocked()
        TrackTransition.Play(
            track = track,
            startPositionMs = clipStartMs ?: 0L,
            startPaused = false,
            isFromContext = false,
            isPlayOnce = true,
            isClip = clipStartMs != null,
        )
    }

    /**
     * Advances to the next playable track (respecting Sleep Timer End-of-Track, Play Once
     * return points, Repeat Track on auto-advance, and the three-tier queue order).
     */
    fun nextTrack(
        auto: Boolean,
        recentUris: List<String> = emptyList(),
        seed: Long = ShuffleEngine.defaultSeed(contextIndex + 2),
    ): TrackTransition = synchronized(lock) {
        if (auto && sleepTimer is SleepTimerState.EndOfTrack) {
            sleepTimer = SleepTimerState.Off
            publishLocked()
            return TrackTransition.StopOrPause
        }

        if (playOnceReturnPoint != null) {
            return finishPlayOnceLocked(recentUris, seed)
        }

        if (auto && repeatMode == RepeatMode.TRACK) {
            val current = currentTrackLocked() ?: return TrackTransition.StopOrPause
            if (current.playable && !isBlockedLocked(current)) {
                return TrackTransition.Play(
                    track = current,
                    startPositionMs = 0L,
                    isFromContext = isFromContextLocked(),
                )
            }
        }

        val next = advanceToNextTrackLocked(recentUris, seed) ?: return run {
            publishLocked()
            TrackTransition.StopOrPause
        }
        markStartedLocked(next, isOnce = false)
        publishLocked()
        TrackTransition.Play(
            track = next,
            startPositionMs = 0L,
            isFromContext = isFromContextLocked(),
        )
    }

    /**
     * Returns the previous track using actual playback history first (re-inserting a manually
     * queued track back at `upNext[0]` when leaving it), then falling back to queue traversal.
     */
    fun previousTrack(): TrackTransition = synchronized(lock) {
        if (playOnceReturnPoint != null) {
            return finishPlayOnceLocked(emptyList(), ShuffleEngine.defaultSeed(contextIndex))
        }

        val prev = previousPlayedLocked() ?: previousFromQueueLocked() ?: return TrackTransition.NoChange
        markStartedLocked(prev, isOnce = false)
        publishLocked()
        TrackTransition.Play(
            track = prev,
            startPositionMs = 0L,
            isFromContext = isFromContextLocked(),
        )
    }

    /**
     * Updates active snoozed track URIs (from `SnoozedTrackDao`).
     * If the currently playing track was newly snoozed while playing, immediately advances
     * to the next eligible track (or stops/pauses if none remain).
     */
    fun updateSnoozedUris(
        activeSnoozedUris: Set<String>,
        isCurrentlyPlaying: Boolean,
        recentUris: List<String> = emptyList(),
        seed: Long = ShuffleEngine.defaultSeed(contextIndex + 3),
    ): TrackTransition = synchronized(lock) {
        val current = currentTrackLocked()
        val wasSnoozed = current != null && current.uri in snoozedUris
        snoozedUris = activeSnoozedUris

        val isNowSnoozed = current != null && current.uri in snoozedUris
        if (!wasSnoozed && isNowSnoozed && isCurrentlyPlaying) {
            val transition = if (playOnceReturnPoint != null) {
                finishPlayOnceLocked(recentUris, seed)
            } else {
                val next = advanceToNextTrackLocked(recentUris, seed)
                if (next != null) {
                    markStartedLocked(next, isOnce = false)
                    publishLocked()
                    TrackTransition.Play(
                        track = next,
                        startPositionMs = 0L,
                        isFromContext = isFromContextLocked(),
                    )
                } else {
                    publishLocked()
                    TrackTransition.StopOrPause
                }
            }
            return transition
        }

        publishLocked()
        TrackTransition.NoChange
    }

    fun canUndoNow(): Boolean = synchronized(lock) {
        pruneExpiredUndoLocked()
        pendingUndo != null || playOnceReturnPoint != null
    }

    /**
     * Undoes the last queue removal/clear, context switch (within 30 seconds), or exits Play Once.
     */
    fun undo(): TrackTransition = synchronized(lock) {
        pruneExpiredUndoLocked()
        val currentUndo = pendingUndo
        val keepPlayOnce = currentUndo?.action is UndoAction.UserQueueRemoved ||
            currentUndo?.action is UndoAction.FullQueueSnapshot

        if (playOnceReturnPoint != null && !keepPlayOnce) {
            return finishPlayOnceLocked(emptyList(), ShuffleEngine.defaultSeed(contextIndex))
        }

        val undoItem = pendingUndo ?: return TrackTransition.NoChange
        pendingUndo = null

        val transition = when (val action = undoItem.action) {
            is UndoAction.UserQueueRemoved -> {
                val insertAt = action.index.coerceIn(0, upNext.size)
                upNext.addAll(insertAt, action.tracks)
                TrackTransition.NoChange
            }

            is UndoAction.FullQueueSnapshot -> {
                restoreQueueSnapshotLocked(action.snapshot)
                TrackTransition.NoChange
            }

            is UndoAction.ContextSwitched -> {
                restoreSessionInternal(action.session)
                TrackTransition.Play(
                    track = action.session.currentTrack,
                    startPositionMs = action.session.positionMs,
                    isFromContext = !action.session.isManualQueue && action.session.autoplayCurrent == null,
                )
            }
        }
        publishLocked()
        transition
    }

    fun captureSessionSnapshot(
        accountKey: String,
        currentPositionMs: Long,
    ): SavedSessionSnapshot? = synchronized(lock) {
        val track = currentTrackLocked() ?: return null
        if (contextTracks.isEmpty()) return null
        SavedSessionSnapshot(
            accountKey = accountKey,
            label = contextLabel,
            contextUri = contextUri,
            currentTrack = track,
            positionMs = currentPositionMs.coerceAtLeast(0L),
            contextTracks = contextTracks.toList(),
            contextIndex = contextIndex,
            shuffleEnabled = shuffleEnabled,
            shuffleOrder = shuffleOrder.toList(),
            repeatMode = repeatMode,
            autoAdvance = autoAdvance,
            isManualQueue = isManual,
            upNext = upNext.toList(),
            autoplayTracks = autoplayTracks.toList(),
            autoplayNext = autoplayNext,
            autoplayCurrent = autoplayCurrent,
            updatedAtMs = clock(),
        )
    }

    /**
     * Restores a persisted session snapshot and returns the outgoing session (to save)
     * plus the [TrackTransition] to resume playback at the exact saved position.
     */
    fun restoreSession(
        snapshot: SavedSessionSnapshot,
        currentAccountKey: String = "",
        currentPositionMs: Long = 0L,
    ): Pair<TrackTransition, SavedSessionSnapshot?> = synchronized(lock) {
        if (!snapshot.isValid()) return TrackTransition.NoChange to null
        val outgoing = leaveContextInternal(currentAccountKey, currentPositionMs)
        restoreSessionInternal(snapshot)
        publishLocked()
        TrackTransition.Play(
            track = snapshot.currentTrack,
            startPositionMs = snapshot.positionMs,
            isFromContext = !snapshot.isManualQueue && snapshot.autoplayCurrent == null,
        ) to outgoing
    }

    fun startSleepTimerMinutes(minutes: Int) = synchronized(lock) {
        val safeMinutes = minutes.coerceAtLeast(1)
        sleepTimer = SleepTimerState.Countdown(
            endsAtMs = clock() + safeMinutes * 60_000L,
            totalMinutes = safeMinutes,
        )
        publishLocked()
    }

    fun startSleepTimerEndOfTrack() = synchronized(lock) {
        val uri = currentTrackLocked()?.uri ?: return
        sleepTimer = SleepTimerState.EndOfTrack(uri)
        publishLocked()
    }

    fun cancelSleepTimer() = synchronized(lock) {
        sleepTimer = SleepTimerState.Off
        publishLocked()
    }

    fun setSleepFadeEnabled(enabled: Boolean) = synchronized(lock) {
        sleepFadeEnabled = enabled
        publishLocked()
    }

    fun evaluateSleepTimer(
        currentPositionMs: Long,
        currentDurationMs: Long,
    ): SleepTimerEvaluation = synchronized(lock) {
        val evaluation = SleepFadeCalculator.evaluate(
            state = sleepTimer,
            nowMs = clock(),
            currentTrackUri = currentTrackLocked()?.uri,
            currentPositionMs = currentPositionMs,
            currentDurationMs = currentDurationMs,
            fadeEnabled = sleepFadeEnabled,
        )
        if (evaluation.shouldPauseNow) {
            sleepTimer = SleepTimerState.Off
            publishLocked()
        }
        evaluation
    }

    fun peekNextTrack(): Track? = synchronized(lock) {
        buildUpcomingRefs().firstOrNull { it.track.playable }?.track
    }

    fun nextCrossfadeMs(): Long = synchronized(lock) {
        if (!autoAdvance || repeatMode == RepeatMode.TRACK || playOnceReturnPoint != null) {
            return 0L
        }
        val current = currentTrackLocked() ?: return 0L
        val nextItem = buildUpcomingRefs().firstOrNull { it.track.playable } ?: return 0L
        val nextSource = nextItem.source
        val nextIsImmediateContext = nextSource is UpcomingSource.Context &&
            nextSource.index == contextIndex + 1
        ShuffleEngine.computeCrossfadeMs(
            current = current,
            next = nextItem.track,
            configuredCrossfadeMs = crossfadeMs,
            smartCrossfade = smartCrossfade,
            shuffleEnabled = shuffleEnabled,
            contextUri = contextUri,
            isFromContext = isFromContextLocked(),
            nextIsImmediateContextTrack = nextIsImmediateContext,
        )
    }

    /** Refreshes `canUndo` state after time passes (e.g., from a periodic UI ticker). */
    fun refreshUndoExpiration() = synchronized(lock) {
        if (pruneExpiredUndoLocked()) {
            publishLocked()
        }
    }

    // --- Internal helpers ---

    private fun isBlockedLocked(track: Track): Boolean =
        track.uri in snoozedUris ||
            track.artists.any { it.uri.isNotEmpty() && it.uri in blockedArtistUris }

    private fun isFromContextLocked(): Boolean =
        !isManual && autoplayCurrent == null && playOnceReturnPoint == null

    private fun currentTrackLocked(): Track? =
        playOnceTrack
            ?: autoplayCurrent?.let { autoplayTracks.getOrNull(it) }
            ?: contextTracks.getOrNull(contextIndex)

    private fun rememberShuffleForUri(uri: String, enabled: Boolean) {
        if (uri.startsWith("spotify:playlist:") || uri == COLLECTION_TRACKS_URI) {
            shuffleByPlaylist[uri] = enabled
        }
    }

    private fun replaceContextInternal(
        label: String,
        uri: String,
        tracks: List<Track>,
        startIndex: Int,
    ) {
        playedHistory.clear()
        audible = null
        isManual = false
        playOnceReturnPoint = null
        playOnceTrack = null

        if (uri.startsWith("spotify:album:")) {
            shuffleEnabled = false
        } else {
            shuffleByPlaylist[uri]?.let { shuffleEnabled = it }
        }
        rememberShuffleForUri(uri, shuffleEnabled)

        revision++
        contextTracks = tracks.toMutableList()
        contextLabel = label
        contextUri = uri
        contextIndex = startIndex.coerceIn(0, tracks.lastIndex)
        upNext.clear()
        autoplayTracks.clear()
        autoplayNext = 0
        autoplayCurrent = null
        seenUris.clear()
        for (track in contextTracks) {
            if (track.uri.isNotEmpty()) seenUris.add(track.uri)
        }
    }

    private fun findFirstEligibleContextIndex(startIndex: Int): Int? {
        val len = contextTracks.size
        if (len == 0) return null
        val start = startIndex.coerceIn(0, len - 1)
        for (offset in 0 until len) {
            val idx = (start + offset) % len
            val track = contextTracks[idx]
            if (track.playable && !isBlockedLocked(track)) return idx
        }
        return null
    }

    private fun resetShuffleInternal(
        firstIndex: Int,
        recentUris: List<String>,
        seed: Long,
    ) {
        shufflePos = 0
        shuffleOrder.clear()
        if (shuffleEnabled && contextTracks.isNotEmpty()) {
            shuffleOrder.addAll(
                ShuffleEngine.generateOrder(
                    tracks = contextTracks,
                    startIndex = firstIndex,
                    mode = shuffleMode,
                    recentUris = recentUris,
                    seed = seed,
                ),
            )
        }
    }

    private fun leaveContextInternal(
        accountKey: String,
        currentPositionMs: Long,
    ): SavedSessionSnapshot? {
        pendingUndo = null
        val track = playOnceReturnPoint?.track ?: currentTrackLocked()
        val positionMs = playOnceReturnPoint?.positionMs ?: currentPositionMs.coerceAtLeast(0L)
        playOnceReturnPoint = null
        playOnceTrack = null
        if (track == null || contextTracks.isEmpty()) return null

        val snapshot = SavedSessionSnapshot(
            accountKey = accountKey,
            label = contextLabel,
            contextUri = contextUri,
            currentTrack = track,
            positionMs = positionMs,
            contextTracks = contextTracks.toList(),
            contextIndex = contextIndex,
            shuffleEnabled = shuffleEnabled,
            shuffleOrder = shuffleOrder.toList(),
            repeatMode = repeatMode,
            autoAdvance = autoAdvance,
            isManualQueue = isManual,
            upNext = upNext.toList(),
            autoplayTracks = autoplayTracks.toList(),
            autoplayNext = autoplayNext,
            autoplayCurrent = autoplayCurrent,
            updatedAtMs = clock(),
        )
        setUndoLocked(
            label = "Undo switching from \"${contextLabel.ifBlank { track.title }}\"",
            action = UndoAction.ContextSwitched(snapshot),
        )
        return snapshot
    }

    private fun restoreSessionInternal(snapshot: SavedSessionSnapshot) {
        playOnceReturnPoint = null
        playOnceTrack = null
        playedHistory.clear()
        audible = null
        revision++

        contextTracks = snapshot.contextTracks.toMutableList()
        contextLabel = snapshot.label
        contextUri = snapshot.contextUri
        contextIndex = snapshot.contextIndex.coerceIn(0, contextTracks.lastIndex)
        shuffleEnabled = snapshot.shuffleEnabled
        shuffleOrder = snapshot.shuffleOrder.toMutableList()
        shufflePos = shuffleOrder.indexOf(contextIndex).coerceAtLeast(0)
        repeatMode = snapshot.repeatMode
        autoAdvance = snapshot.autoAdvance
        isManual = snapshot.isManualQueue
        upNext = snapshot.upNext.toMutableList()
        autoplayTracks = snapshot.autoplayTracks.toMutableList()
        autoplayNext = snapshot.autoplayNext.coerceIn(0, autoplayTracks.size)
        autoplayCurrent = snapshot.autoplayCurrent
        seenUris.clear()
        contextTracks.forEach { if (it.uri.isNotEmpty()) seenUris.add(it.uri) }
        autoplayTracks.forEach { if (it.uri.isNotEmpty()) seenUris.add(it.uri) }
    }

    private fun finishPlayOnceLocked(
        recentUris: List<String>,
        seed: Long,
    ): TrackTransition {
        val point = playOnceReturnPoint ?: return TrackTransition.NoChange
        playOnceReturnPoint = null
        playOnceTrack = null

        var resumeTrack = point.track
        var resumePositionMs = point.positionMs
        var resumePaused = point.wasPaused

        if (resumeTrack == null) {
            publishLocked()
            return TrackTransition.StopOrPause
        }

        if (resumeTrack.uri in snoozedUris) {
            val next = advanceToNextTrackLocked(recentUris, seed)
            if (next != null) {
                resumeTrack = next
                resumePositionMs = 0L
            } else {
                resumePaused = true
            }
        }

        publishLocked()
        return TrackTransition.Play(
            track = resumeTrack,
            startPositionMs = resumePositionMs,
            startPaused = resumePaused,
            isFromContext = isFromContextLocked(),
        )
    }

    private fun advanceToNextTrackLocked(
        recentUris: List<String>,
        seed: Long,
    ): Track? {
        while (upNext.isNotEmpty()) {
            val candidate = upNext.removeAt(0)
            if (candidate.playable && !isBlockedLocked(candidate)) {
                isManual = true
                return candidate
            }
        }

        val len = contextTracks.size
        repeat(len.coerceAtLeast(1)) {
            val idx = nextContextIndexLocked(recentUris, seed) ?: return@repeat
            contextIndex = idx
            val track = contextTracks.getOrNull(idx)
            if (track != null && track.playable && !isBlockedLocked(track)) {
                autoplayCurrent = null
                isManual = false
                return track
            }
        }

        while (autoplayNext < autoplayTracks.size) {
            val idx = autoplayNext
            autoplayNext++
            val track = autoplayTracks[idx]
            if (track.playable && !isBlockedLocked(track)) {
                autoplayCurrent = idx
                isManual = false
                return track
            }
        }
        return null
    }

    private fun nextContextIndexLocked(
        recentUris: List<String>,
        seed: Long,
    ): Int? {
        val len = contextTracks.size
        if (len == 0) return null
        return if (shuffleEnabled) {
            if (shuffleOrder.size != len) {
                resetShuffleInternal(contextIndex.coerceIn(0, len - 1), recentUris, seed)
            }
            var n = shufflePos + 1
            while (n < shuffleOrder.size) {
                val idx = shuffleOrder[n]
                if (idx in 0 until len) {
                    shufflePos = n
                    return idx
                }
                n++
            }
            if (repeatMode == RepeatMode.CONTEXT) {
                val start = java.lang.Long.remainderUnsigned(seed, len.toLong()).toInt()
                resetShuffleInternal(start, recentUris, seed)
                start
            } else {
                null
            }
        } else {
            val next = contextIndex + 1
            when {
                next < len -> next
                repeatMode == RepeatMode.CONTEXT -> 0
                else -> null
            }
        }
    }

    private fun markStartedLocked(track: Track, isOnce: Boolean) {
        if (isOnce) return
        val next = PlayedEntry(
            track = track,
            contextIndex = contextIndex,
            manual = isManual,
            autoplayCurrent = autoplayCurrent,
            autoplayNext = autoplayNext,
        )
        val previous = audible
        audible = next
        if (previous != null && (
                previous.track.uri != track.uri ||
                    previous.contextIndex != contextIndex ||
                    previous.manual != isManual ||
                    previous.autoplayCurrent != autoplayCurrent
                )
        ) {
            playedHistory.addFirst(previous)
            while (playedHistory.size > HISTORY_LIMIT) playedHistory.removeLast()
        }
    }

    private fun previousPlayedLocked(): Track? {
        while (playedHistory.isNotEmpty()) {
            val entry = playedHistory.removeFirst()
            if (isBlockedLocked(entry.track)) continue
            audible?.let { leaving ->
                if (leaving.manual) upNext.add(0, leaving.track)
            }
            contextIndex = entry.contextIndex
            if (shuffleEnabled && shuffleOrder.isNotEmpty()) {
                shufflePos = shuffleOrder.indexOf(entry.contextIndex).coerceAtLeast(0)
            }
            autoplayCurrent = entry.autoplayCurrent
            autoplayNext = entry.autoplayNext
            isManual = entry.manual
            return entry.track
        }
        return null
    }

    private fun previousFromQueueLocked(): Track? {
        isManual = false
        val len = contextTracks.size
        if (len == 0) return null

        autoplayCurrent?.let { current ->
            var cur = current
            while (cur > 0) {
                cur--
                val track = autoplayTracks[cur]
                if (track.playable && !isBlockedLocked(track)) {
                    autoplayCurrent = cur
                    autoplayNext = cur + 1
                    return track
                }
            }
            autoplayCurrent = null
            autoplayNext = 0
            contextTracks.getOrNull(contextIndex)?.let { track ->
                if (track.playable && !isBlockedLocked(track)) return track
            }
        }

        if (shuffleEnabled && shuffleOrder.size == len) {
            while (shufflePos > 0) {
                shufflePos--
                val idx = shuffleOrder[shufflePos]
                val track = contextTracks.getOrNull(idx)
                if (track != null && track.playable && !isBlockedLocked(track)) {
                    contextIndex = idx
                    return track
                }
            }
            return null
        }

        for (idx in (contextIndex - 1) downTo 0) {
            val track = contextTracks[idx]
            if (track.playable && !isBlockedLocked(track)) {
                contextIndex = idx
                return track
            }
        }
        if (repeatMode == RepeatMode.CONTEXT) {
            for (idx in (len - 1) downTo 0) {
                val track = contextTracks[idx]
                if (track.playable && !isBlockedLocked(track)) {
                    contextIndex = idx
                    return track
                }
            }
        }
        return null
    }

    private fun selectSourceInternal(source: UpcomingSource): Track? = when (source) {
        is UpcomingSource.UserQueue -> {
            if (source.index in upNext.indices) {
                isManual = true
                upNext.removeAt(source.index)
            } else {
                null
            }
        }

        is UpcomingSource.Context -> {
            val track = contextTracks.getOrNull(source.index) ?: return null
            isManual = false
            contextIndex = source.index
            autoplayCurrent = null
            if (shuffleEnabled) {
                val pos = shuffleOrder.indexOf(source.index)
                if (pos >= 0) {
                    shufflePos = pos
                } else {
                    resetShuffleInternal(source.index, emptyList(), ShuffleEngine.defaultSeed(source.index))
                }
            }
            track
        }

        is UpcomingSource.Autoplay -> {
            if (source.index in autoplayTracks.indices) {
                autoplayCurrent = source.index
                autoplayNext = source.index + 1
                isManual = false
                autoplayTracks[source.index]
            } else {
                null
            }
        }
    }

    private fun removeContextUpcomingInternal(index: Int): Boolean {
        if (index !in contextTracks.indices || (autoplayCurrent == null && index == contextIndex)) {
            return false
        }
        contextTracks.removeAt(index)
        if (index < contextIndex) contextIndex--
        if (shuffleOrder.isNotEmpty()) {
            val pos = shuffleOrder.indexOf(index)
            if (pos >= 0) {
                shuffleOrder.removeAt(pos)
                if (pos < shufflePos) shufflePos--
            }
            for (i in shuffleOrder.indices) {
                if (shuffleOrder[i] > index) shuffleOrder[i]--
            }
            shufflePos = if (shuffleOrder.isEmpty()) 0 else shufflePos.coerceIn(0, shuffleOrder.lastIndex)
        }
        return true
    }

    private fun clearContextUpcomingInternal(): Boolean {
        if (contextTracks.size <= 1 || contextIndex !in contextTracks.indices) return false
        val current = contextTracks[contextIndex]
        contextTracks.clear()
        contextTracks.add(current)
        contextIndex = 0
        resetShuffleInternal(0, emptyList(), ShuffleEngine.defaultSeed(0))
        return true
    }

    private fun removeAutoplayInternal(index: Int): Boolean {
        if (index !in autoplayTracks.indices || autoplayCurrent == index) return false
        autoplayTracks.removeAt(index)
        if (index < autoplayNext) autoplayNext--
        autoplayCurrent?.let { cur ->
            if (index < cur) autoplayCurrent = cur - 1
        }
        return true
    }

    private fun clearAutoplayInternal(): Boolean {
        if (autoplayNext >= autoplayTracks.size) return false
        autoplayTracks = autoplayTracks.subList(0, autoplayNext).toMutableList()
        return true
    }

    private fun buildUpcomingRefs(): List<UpcomingItem> {
        val result = ArrayList<UpcomingItem>()
        for (i in upNext.indices) {
            val t = upNext[i]
            if (!isBlockedLocked(t)) result.add(UpcomingItem(UpcomingSource.UserQueue(i), t))
        }

        val len = contextTracks.size
        val shuffled = shuffleEnabled && shuffleOrder.size == len
        val start = (if (shuffled) shufflePos else contextIndex) + 1
        val wrap = when {
            repeatMode == RepeatMode.CONTEXT && shuffled -> len
            repeatMode == RepeatMode.CONTEXT -> start.coerceAtMost(len)
            else -> 0
        }

        for (pos in start until len) {
            val index = if (shuffled) shuffleOrder[pos] else pos
            val t = contextTracks.getOrNull(index) ?: continue
            if (!isBlockedLocked(t)) result.add(UpcomingItem(UpcomingSource.Context(index), t))
        }
        for (pos in 0 until wrap) {
            val index = if (shuffled) shuffleOrder[pos] else pos
            val t = contextTracks.getOrNull(index) ?: continue
            if (!isBlockedLocked(t)) result.add(UpcomingItem(UpcomingSource.Context(index), t))
        }

        val tail = if (len > 0 && repeatMode != RepeatMode.CONTEXT) autoplayTracks.size else 0
        for (i in autoplayNext until tail) {
            val t = autoplayTracks[i]
            if (!isBlockedLocked(t)) result.add(UpcomingItem(UpcomingSource.Autoplay(i), t))
        }
        return result
    }

    private fun setUndoLocked(label: String, action: UndoAction) {
        pendingUndo = TimedUndo(
            label = label,
            action = action,
            createdAtMs = clock(),
        )
    }

    private fun pruneExpiredUndoLocked(): Boolean {
        val undo = pendingUndo ?: return false
        if (clock() - undo.createdAtMs > UNDO_WINDOW_MS) {
            pendingUndo = null
            return true
        }
        return false
    }

    private fun captureQueueSnapshotLocked(): QueueSnapshot = QueueSnapshot(
        upNext = upNext.toList(),
        contextTracks = contextTracks.toList(),
        contextIndex = contextIndex,
        shuffleOrder = shuffleOrder.toList(),
        shufflePos = shufflePos,
        autoplayTracks = autoplayTracks.toList(),
        autoplayNext = autoplayNext,
        autoplayCurrent = autoplayCurrent,
    )

    private fun restoreQueueSnapshotLocked(snapshot: QueueSnapshot) {
        upNext = snapshot.upNext.toMutableList()
        contextTracks = snapshot.contextTracks.toMutableList()
        contextIndex = snapshot.contextIndex
        shuffleOrder = snapshot.shuffleOrder.toMutableList()
        shufflePos = snapshot.shufflePos
        autoplayTracks = snapshot.autoplayTracks.toMutableList()
        autoplayNext = snapshot.autoplayNext
        autoplayCurrent = snapshot.autoplayCurrent
    }

    private fun publishLocked() {
        pruneExpiredUndoLocked()
        val allUpcoming = buildUpcomingRefs()
        val totalDuration = allUpcoming.sumOf { it.track.durationMs.coerceAtLeast(0L) }
        val activeUndo = pendingUndo
        val canUndo = activeUndo != null || playOnceReturnPoint != null
        val undoLabel = activeUndo?.label ?: if (playOnceReturnPoint != null) "Return to previous song" else null
        val undoExpiresAtMs = activeUndo?.let { it.createdAtMs + UNDO_WINDOW_MS }

        _state.value = QueueState(
            currentTrack = currentTrackLocked(),
            contextLabel = contextLabel,
            contextUri = contextUri,
            contextTracks = contextTracks.toList(),
            contextIndex = contextIndex,
            upcoming = allUpcoming.take(UPCOMING_PREVIEW_LIMIT),
            totalUpcomingCount = allUpcoming.size,
            totalUpcomingDurationMs = totalDuration,
            userQueueCount = upNext.count { !isBlockedLocked(it) },
            shuffleEnabled = shuffleEnabled,
            shuffleMode = shuffleMode,
            repeatMode = repeatMode,
            autoAdvance = autoAdvance,
            gapless = gapless,
            crossfadeMs = crossfadeMs,
            smartCrossfade = smartCrossfade,
            isPlayOnceActive = playOnceReturnPoint != null,
            isClipActive = playOnceReturnPoint?.isClip == true,
            isFromContext = isFromContextLocked(),
            canUndo = canUndo,
            undoLabel = undoLabel,
            undoExpiresAtMs = undoExpiresAtMs,
            sleepTimer = sleepTimer,
            sleepFadeEnabled = sleepFadeEnabled,
            snoozedUris = snoozedUris,
            blockedArtistUris = blockedArtistUris,
            revision = revision,
        )
    }

    private data class PlayedEntry(
        val track: Track,
        val contextIndex: Int,
        val manual: Boolean,
        val autoplayCurrent: Int?,
        val autoplayNext: Int,
    )

    private data class QueueSnapshot(
        val upNext: List<Track>,
        val contextTracks: List<Track>,
        val contextIndex: Int,
        val shuffleOrder: List<Int>,
        val shufflePos: Int,
        val autoplayTracks: List<Track>,
        val autoplayNext: Int,
        val autoplayCurrent: Int?,
    )

    private sealed interface UndoAction {
        data class UserQueueRemoved(val index: Int, val tracks: List<Track>) : UndoAction
        data class FullQueueSnapshot(val snapshot: QueueSnapshot) : UndoAction
        data class ContextSwitched(val session: SavedSessionSnapshot) : UndoAction
    }

    private data class TimedUndo(
        val label: String,
        val action: UndoAction,
        val createdAtMs: Long,
    )

    companion object {
        const val HISTORY_LIMIT = 200
        const val UNDO_WINDOW_MS = 30_000L
        const val UPCOMING_PREVIEW_LIMIT = 200
        const val COLLECTION_TRACKS_URI = "spotify:collection:tracks"
    }
}
