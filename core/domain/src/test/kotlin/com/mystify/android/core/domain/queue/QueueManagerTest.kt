package com.mystify.android.core.domain.queue

import com.mystify.android.core.model.ArtistRef
import com.mystify.android.core.model.RepeatMode
import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.core.model.Track
import com.mystify.android.core.model.UpcomingSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueManagerTest {

    private var nowMs = 1_000_000L

    private fun manager(): QueueManager = QueueManager(clock = { nowMs })

    private fun track(
        id: String,
        artist: String = "Artist",
        durationMs: Long = 180_000L,
        playable: Boolean = true,
    ): Track = Track(
        uri = "spotify:track:$id",
        title = id,
        artists = listOf(ArtistRef(uri = "spotify:artist:$artist", name = artist)),
        artistNames = artist,
        durationMs = durationMs,
        playable = playable,
    )

    @Test
    fun threeTierQueuePriorityDeduplicatesAutoplayAndSkipsUnplayableOrBlocked() {
        val qm = manager()
        val blocked = track("blocked", artist = "Evil")
        val unplayable = track("gone", playable = false)
        val a = track("a")
        val b = track("b")
        val queued = track("queued")
        val auto1 = track("auto1")
        val autoDup = track("a")

        qm.setBlockedArtists(setOf("spotify:artist:Evil"))
        val (start, _) = qm.setContext(
            label = "Mix",
            uri = "spotify:playlist:p1",
            tracks = listOf(a, unplayable, blocked, b),
            startIndex = 0,
        )
        assertEquals(a, (start as TrackTransition.Play).track)

        qm.addToQueue(queued)
        val added = qm.appendAutoplay(listOf(autoDup, blocked, auto1))
        assertEquals(1, added) // Only `auto1` should be appended.

        // Tier 1: User queue first
        assertEquals(queued, (qm.nextTrack(auto = true) as TrackTransition.Play).track)
        // Tier 2: Context (skipping unplayable & blocked)
        assertEquals(b, (qm.nextTrack(auto = true) as TrackTransition.Play).track)
        // Tier 3: Autoplay
        assertEquals(auto1, (qm.nextTrack(auto = true) as TrackTransition.Play).track)
        // End of queue
        assertEquals(TrackTransition.StopOrPause, qm.nextTrack(auto = true))
    }

    @Test
    fun liveShuffleModeSwitchPreservesCurrentTrackAndRemembersPlaylistShuffle() {
        val qm = manager()
        val tracks = listOf(
            track("1", "A"),
            track("2", "A"),
            track("3", "A"),
            track("4", "B"),
            track("5", "C"),
            track("6", "D"),
        )
        qm.setContext("P1", "spotify:playlist:1", tracks, startIndex = 0, seed = 10L)
        qm.setShuffleEnabled(true, seed = 10L)
        val before = qm.state.value.currentTrack

        // Live switch to Balanced keeps the current song and separates Artist A from slot 0.
        qm.setShuffleMode(ShuffleMode.BALANCED, seed = 20L)
        assertEquals(before, qm.state.value.currentTrack)
        assertNotEquals("A", qm.state.value.upcoming.first().track.primaryArtistKey)

        // Live switch to Fresh moves recently played track to the end.
        val nextUri = qm.state.value.upcoming.first().track.uri
        qm.setShuffleMode(ShuffleMode.FRESH, recentUris = listOf(nextUri), seed = 30L)
        assertEquals(before, qm.state.value.currentTrack)
        assertEquals(nextUri, qm.state.value.upcoming.last().track.uri)

        // Switching to an album disables shuffle automatically.
        qm.setContext("Alb", "spotify:album:1", tracks, startIndex = 0)
        assertFalse(qm.state.value.shuffleEnabled)

        // Returning to playlist 1 restores its remembered shuffle preference.
        qm.setContext("P1", "spotify:playlist:1", tracks, startIndex = 0)
        assertTrue(qm.state.value.shuffleEnabled)
    }

    @Test
    fun moveUpcomingReordersInsideUserQueueContextAndAutoplay() {
        val qm = manager()
        val t1 = track("t1")
        val t2 = track("t2")
        val t3 = track("t3")
        val q1 = track("q1")
        val q2 = track("q2")
        val auto1 = track("auto1")
        val auto2 = track("auto2")

        qm.setContext("List", "spotify:playlist:list", listOf(t1, t2, t3), 0)
        qm.addToQueue(q1)
        qm.addToQueue(q2)
        qm.appendAutoplay(listOf(auto1, auto2))

        // Reorder inside UserQueue (indices 0, 1)
        assertTrue(qm.moveUpcoming(0, 1))
        assertEquals(listOf("q2", "q1"), qm.state.value.upcoming.take(2).map { it.track.title })

        // Reorder inside Context (indices 2, 3)
        assertTrue(qm.moveUpcoming(2, 3))
        assertEquals(listOf("t3", "t2"), qm.state.value.upcoming.subList(2, 4).map { it.track.title })

        // Reorder inside Autoplay (indices 4, 5)
        assertTrue(qm.moveUpcoming(4, 5))
        assertEquals(listOf("auto2", "auto1"), qm.state.value.upcoming.subList(4, 6).map { it.track.title })

        // Cross-tier move is disallowed.
        assertFalse(qm.moveUpcoming(0, 2))
    }

    @Test
    fun playOnceReturnsToInterruptedTrackAndSkipsIfSnoozedDuringDetour() {
        val qm = manager()
        val t1 = track("t1")
        val t2 = track("t2")
        val detour = track("detour")
        val queued = track("queued")

        qm.setContext("List", "spotify:playlist:p", listOf(t1, t2), 0)
        qm.playNext(queued)
        qm.setRepeatMode(RepeatMode.TRACK)

        val once = qm.playOnce(detour, currentPositionMs = 42_500L, isCurrentlyPaused = false) as TrackTransition.Play
        assertTrue(once.isPlayOnce)
        assertEquals(detour, once.track)
        assertTrue(qm.state.value.isPlayOnceActive)

        val back = qm.nextTrack(auto = true) as TrackTransition.Play
        assertEquals(t1, back.track)
        assertEquals(42_500L, back.startPositionMs)
        assertFalse(back.startPaused)
        assertFalse(qm.state.value.isPlayOnceActive)
        assertEquals(RepeatMode.TRACK, qm.state.value.repeatMode)
        assertEquals(queued, qm.peekNextTrack())

        // If the interrupted song gets snoozed during Play Once, advance to next eligible track.
        qm.playOnce(detour, currentPositionMs = 15_000L, isCurrentlyPaused = false)
        qm.updateSnoozedUris(setOf(t1.uri), isCurrentlyPlaying = false)
        val skippedBack = qm.nextTrack(auto = true) as TrackTransition.Play
        assertEquals(queued, skippedBack.track)
        assertEquals(0L, skippedBack.startPositionMs)
    }

    @Test
    fun snoozingCurrentlyPlayingTrackAdvancesImmediately() {
        val qm = manager()
        val t1 = track("t1")
        val t2 = track("t2")
        val t3 = track("t3")

        qm.setContext("List", "spotify:playlist:p", listOf(t1, t2, t3), 0)
        // Snoozing an upcoming track does not interrupt the current song.
        assertEquals(
            TrackTransition.NoChange,
            qm.updateSnoozedUris(setOf(t2.uri), isCurrentlyPlaying = true),
        )
        assertEquals(listOf("t3"), qm.state.value.upcoming.map { it.track.title })

        // Snoozing the active track immediately jumps to `t3`.
        val transition = qm.updateSnoozedUris(setOf(t1.uri, t2.uri), isCurrentlyPlaying = true)
        assertEquals(t3, (transition as TrackTransition.Play).track)
    }

    @Test
    fun undoWorksWithin30SecondsAndExpiresAfterward() {
        val qm = manager()
        val t1 = track("t1")
        val t2 = track("t2")
        val queued = track("queued")

        qm.setContext("List", "spotify:playlist:p", listOf(t1, t2), 0)
        qm.addToQueue(queued)
        assertTrue(qm.removeUpcoming(UpcomingSource.UserQueue(0)))
        assertTrue(qm.canUndoNow())
        assertEquals(0, qm.state.value.userQueueCount)

        // Within 30 seconds -> restores queued track.
        nowMs += 29_000L
        assertEquals(TrackTransition.NoChange, qm.undo())
        assertEquals(1, qm.state.value.userQueueCount)
        assertEquals(queued, qm.state.value.upcoming.first().track)

        // Past 30 seconds -> expired and ignored.
        assertTrue(qm.clearUserQueue())
        nowMs += 30_001L
        assertFalse(qm.canUndoNow())
        assertEquals(TrackTransition.NoChange, qm.undo())
        assertEquals(0, qm.state.value.userQueueCount)

        // Context switch undo restores previous track & position.
        val other = track("other")
        qm.setContext("Other", "spotify:playlist:other", listOf(other), 0, currentPositionMs = 55_000L)
        assertTrue(qm.canUndoNow())
        val restored = qm.undo() as TrackTransition.Play
        assertEquals(t1, restored.track)
        assertEquals(55_000L, restored.startPositionMs)
    }

    @Test
    fun sessionSnapshotCapturesAndRestoresStateAndRejectsInvalidSnapshots() {
        val qm = manager()
        val tracks = listOf(track("1", "A"), track("2", "B"), track("3", "C"))
        val queued = track("queued")

        qm.setContext("Saved", "spotify:playlist:saved", tracks, startIndex = 1)
        qm.setShuffleEnabled(true, seed = 42L)
        qm.setRepeatMode(RepeatMode.CONTEXT)
        qm.addToQueue(queued)
        val snapshot = qm.captureSessionSnapshot(accountKey = "acc1", currentPositionMs = 77_000L)
        assertNotNull(snapshot)
        assertTrue(snapshot!!.isValid())

        // Invalid snapshot is rejected safely.
        assertFalse(snapshot.copy(contextIndex = 99).isValid())
        assertEquals(
            TrackTransition.NoChange,
            qm.restoreSession(snapshot.copy(contextIndex = 99)).first,
        )

        // Switch away, then restore.
        qm.setContext("Temp", "spotify:playlist:temp", listOf(track("x")), 0)
        val (restoredTransition, _) = qm.restoreSession(snapshot, currentAccountKey = "acc1")
        val play = restoredTransition as TrackTransition.Play
        assertEquals("2", play.track.title)
        assertEquals(77_000L, play.startPositionMs)
        assertTrue(qm.state.value.shuffleEnabled)
        assertEquals(RepeatMode.CONTEXT, qm.state.value.repeatMode)
        assertEquals(queued, qm.state.value.upcoming.first().track)
    }

    @Test
    fun sleepTimerFadesDuringLastMinutePausesAtZeroAndBlocksAutoAdvance() {
        val qm = manager()
        val t1 = track("t1", durationMs = 120_000L)
        val t2 = track("t2", durationMs = 120_000L)
        qm.setContext("Sleep", "spotify:playlist:sleep", listOf(t1, t2), 0)

        // Countdown of 2 minutes (120s).
        qm.startSleepTimerMinutes(2)
        assertEquals(1f, qm.evaluateSleepTimer(0L, 120_000L).fadeGain, 0.001f)

        // Advance to 30s remaining -> fadeGain should be 0.5.
        nowMs += 90_000L
        assertEquals(0.5f, qm.evaluateSleepTimer(0L, 120_000L).fadeGain, 0.001f)

        // Disable fade -> stays at 1.0 even inside last minute.
        qm.setSleepFadeEnabled(false)
        assertEquals(1f, qm.evaluateSleepTimer(0L, 120_000L).fadeGain, 0.001f)

        // Advance to expiration -> pauses and clears timer.
        nowMs += 30_000L
        val done = qm.evaluateSleepTimer(0L, 120_000L)
        assertTrue(done.shouldPauseNow)
        assertEquals(SleepTimerState.Off, qm.state.value.sleepTimer)

        // EndOfTrack fades during last 60s and blocks auto-advance.
        qm.setSleepFadeEnabled(true)
        qm.startSleepTimerEndOfTrack()
        val eotEval = qm.evaluateSleepTimer(currentPositionMs = 90_000L, currentDurationMs = 120_000L)
        assertEquals(0.5f, eotEval.fadeGain, 0.001f)
        assertTrue(eotEval.blockAutoAdvance)
        assertEquals(TrackTransition.StopOrPause, qm.nextTrack(auto = true))
        assertNull(qm.state.value.undoExpiresAtMs)
    }
}
