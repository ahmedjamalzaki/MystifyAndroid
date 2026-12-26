package com.mystify.android.core.domain.shuffle

import com.mystify.android.core.model.AlbumRef
import com.mystify.android.core.model.ArtistRef
import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleEngineTest {

    private fun track(
        id: String,
        artist: String,
        durationMs: Long = 180_000L,
        albumUri: String = "spotify:album:default",
        trackNumber: Int = 1,
    ): Track = Track(
        uri = "spotify:track:$id",
        title = id,
        artists = listOf(ArtistRef(uri = "spotify:artist:$artist", name = artist)),
        artistNames = artist,
        album = AlbumRef(uri = albumUri, name = albumUri),
        durationMs = durationMs,
        trackNumber = trackNumber,
    )

    @Test
    fun randomOrderIsDeterministicAndKeepsStartAtZero() {
        val tracks = (0 until 12).map { track("t$it", "a${it % 3}") }
        val order1 = ShuffleEngine.generateOrder(tracks, startIndex = 5, mode = ShuffleMode.RANDOM, seed = 42L)
        val order2 = ShuffleEngine.generateOrder(tracks, startIndex = 5, mode = ShuffleMode.RANDOM, seed = 42L)

        assertEquals(order1, order2)
        assertEquals(5, order1.first())
        assertEquals(tracks.indices.toSet(), order1.toSet())
    }

    @Test
    fun balancedSeparatesSameArtistTracksWheneverFeasible() {
        val tracks = listOf(
            track("1", "A"), track("2", "A"), track("3", "A"), track("4", "A"),
            track("5", "B"), track("6", "B"), track("7", "B"),
            track("8", "C"), track("9", "C"), track("10", "C"),
        )
        val order = ShuffleEngine.generateOrder(tracks, startIndex = 0, mode = ShuffleMode.BALANCED, seed = 99L)

        assertEquals(0, order.first())
        assertEquals(tracks.indices.toSet(), order.toSet())
        for (i in 1 until order.size) {
            val prevArtist = tracks[order[i - 1]].primaryArtistKey
            val curArtist = tracks[order[i]].primaryArtistKey
            assertNotEquals("Adjacent same artist at position $i ($prevArtist)", prevArtist, curArtist)
        }
    }

    @Test
    fun freshPlacesUnplayedBeforeRecentAndSortsRecentOldestFirst() {
        val tracks = listOf(
            track("anchor", "A"),
            track("unplayed1", "B"),
            track("unplayed2", "C"),
            track("newest", "D"),
            track("middle", "E"),
            track("oldest", "F"),
        )
        // Index 0 = most recently played; duplicates must keep their most-recent rank.
        val recent = listOf(
            "spotify:track:newest",
            "spotify:track:middle",
            "spotify:track:oldest",
            "spotify:track:newest",
        )
        val order = ShuffleEngine.generateOrder(
            tracks = tracks,
            startIndex = 0,
            mode = ShuffleMode.FRESH,
            recentUris = recent,
            seed = 7L,
        )
        val orderedIds = order.map { tracks[it].title }

        assertEquals("anchor", orderedIds[0])
        assertTrue(orderedIds.subList(1, 3).toSet() == setOf("unplayed1", "unplayed2"))
        assertEquals(listOf("oldest", "middle", "newest"), orderedIds.subList(3, 6))
    }

    @Test
    fun reorderUpcomingPreservesPlayedPrefixAndAvoidsCurrentArtist() {
        val tracks = listOf(
            track("p0", "X"),
            track("current", "A"),
            track("a2", "A"),
            track("a3", "A"),
            track("b1", "B"),
            track("c1", "C"),
            track("d1", "D"),
        )
        val currentOrder = listOf(0, 1, 2, 3, 4, 5, 6)
        val updated = ShuffleEngine.reorderUpcoming(
            tracks = tracks,
            currentOrder = currentOrder,
            currentShufflePos = 1,
            mode = ShuffleMode.BALANCED,
            seed = 123L,
        )

        assertEquals(listOf(0, 1), updated.subList(0, 2))
        assertEquals(tracks.indices.toSet(), updated.toSet())
        assertNotEquals("A", tracks[updated[2]].primaryArtistKey)
    }

    @Test
    fun smartCrossfadePreservesConsecutiveAlbumTracksAndSkipsEpisodes() {
        val a1 = track("1", "A", albumUri = "spotify:album:1", trackNumber = 1)
        val a2 = track("2", "A", albumUri = "spotify:album:1", trackNumber = 2)
        val other = track("3", "B", albumUri = "spotify:album:2", trackNumber = 1)
        val episode = Track(uri = "spotify:episode:ep1", title = "Ep 1", durationMs = 600_000L)

        assertEquals(
            0L,
            ShuffleEngine.computeCrossfadeMs(
                current = a1,
                next = a2,
                configuredCrossfadeMs = 6_000L,
                smartCrossfade = true,
                shuffleEnabled = false,
            ),
        )
        assertEquals(
            6_000L,
            ShuffleEngine.computeCrossfadeMs(
                current = a1,
                next = other,
                configuredCrossfadeMs = 6_000L,
                smartCrossfade = true,
                shuffleEnabled = false,
            ),
        )
        assertEquals(
            0L,
            ShuffleEngine.computeCrossfadeMs(
                current = a1,
                next = episode,
                configuredCrossfadeMs = 6_000L,
                smartCrossfade = true,
                shuffleEnabled = false,
            ),
        )
        assertFalse(
            ShuffleEngine.shouldPreserveAlbumTransition(
                current = a1,
                next = a2,
                smartCrossfade = true,
                shuffleEnabled = true,
                contextUri = "spotify:album:1",
                isFromContext = true,
                nextIsImmediateContextTrack = true,
            ),
        )
    }
}
