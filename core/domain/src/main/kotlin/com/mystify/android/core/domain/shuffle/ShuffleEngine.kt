package com.mystify.android.core.domain.shuffle

import com.mystify.android.core.model.ShuffleMode
import com.mystify.android.core.model.Track
import java.util.PriorityQueue

/**
 * Pure Kotlin port of Mystify's Rust shuffle and smart-transition logic
 * (`crates/mystify-player/src/listening.rs` and `crates/mystify-player/src/queue.rs`).
 */
object ShuffleEngine {

    /** Number of most recent plays considered by [ShuffleMode.FRESH]. */
    const val FRESH_HISTORY_LIMIT = 200

    /** Minimum effective crossfade duration in milliseconds (matches Rust `length >= 500`). */
    const val MIN_CROSSFADE_MS = 500L

    /** Maximum user-configurable crossfade duration in milliseconds. */
    const val MAX_CROSSFADE_MS = 12_000L

    private val GOLDEN_RATIO_64: Long = 0x9E37_79B9_7F4A_7C15uL.toLong()
    private val SEED_SALT: Long = 0xA5A5_5A5A_1234_5678uL.toLong()

    fun defaultSeed(extra: Int): Long {
        val nanos = System.nanoTime()
        return nanos xor (extra.toLong() * GOLDEN_RATIO_64) xor SEED_SALT
    }

    /**
     * Generates a complete shuffle order of indices `0 until tracks.size`, fixing [startIndex]
     * at position `0` and ordering `1..lastIndex` according to [mode].
     */
    fun generateOrder(
        tracks: List<Track>,
        startIndex: Int,
        mode: ShuffleMode,
        recentUris: List<String> = emptyList(),
        seed: Long = defaultSeed(startIndex),
    ): List<Int> {
        val size = tracks.size
        if (size == 0) return emptyList()

        val order = IntArray(size) { it }
        val safeStart = startIndex.coerceIn(0, size - 1)
        swap(order, 0, safeStart)

        reorderInPlace(
            tracks = tracks,
            order = order,
            fromInclusive = 0,
            mode = mode,
            recentUris = recentUris,
            seed = seed,
        )
        return order.toList()
    }

    /**
     * Live non-interrupting shuffle mode switch:
     * Keeps `currentOrder[0..currentShufflePos]` untouched, uses `currentOrder[currentShufflePos]`
     * as the fixed anchor so [ShuffleMode.BALANCED] avoids immediately repeating the currently
     * playing track's artist, and reorders only the unplayed tail.
     */
    fun reorderUpcoming(
        tracks: List<Track>,
        currentOrder: List<Int>,
        currentShufflePos: Int,
        mode: ShuffleMode,
        recentUris: List<String> = emptyList(),
        seed: Long = defaultSeed(currentShufflePos),
    ): List<Int> {
        if (tracks.isEmpty()) return emptyList()
        if (currentOrder.size != tracks.size) {
            val anchor = currentShufflePos.coerceIn(0, tracks.lastIndex)
            return generateOrder(tracks, anchor, mode, recentUris, seed)
        }
        val order = currentOrder.toIntArray()
        val safePos = currentShufflePos.coerceIn(0, order.lastIndex)
        reorderInPlace(
            tracks = tracks,
            order = order,
            fromInclusive = safePos,
            mode = mode,
            recentUris = recentUris,
            seed = seed,
        )
        return order.toList()
    }

    /**
     * Matches Rust `Listening::reorder(&self, tracks, &mut order[fromInclusive..])`.
     * Element at [fromInclusive] is kept fixed as the anchor.
     */
    private fun reorderInPlace(
        tracks: List<Track>,
        order: IntArray,
        fromInclusive: Int,
        mode: ShuffleMode,
        recentUris: List<String>,
        seed: Long,
    ) {
        val sliceLen = order.size - fromInclusive
        if (sliceLen < 3) return

        val effectiveSeed = if (seed == 0L) SEED_SALT else seed
        shuffleSliceWithSeed(order, fromInclusive + 1, effectiveSeed)

        when (mode) {
            ShuffleMode.RANDOM -> Unit
            ShuffleMode.BALANCED -> balance(tracks, order, fromInclusive)
            ShuffleMode.FRESH -> if (recentUris.isNotEmpty()) {
                applyFreshPartition(tracks, order, fromInclusive, recentUris)
            }
        }
    }

    /**
     * Exact Kotlin port of Rust `shuffle_with_seed` using xorshift64 and Fisher-Yates.
     */
    internal fun shuffleSliceWithSeed(array: IntArray, fromInclusive: Int, initialSeed: Long) {
        var state = if (initialSeed == 0L) SEED_SALT else initialSeed
        for (i in array.lastIndex downTo fromInclusive + 1) {
            state = state xor (state shl 13)
            state = state xor (state ushr 7)
            state = state xor (state shl 17)
            val span = (i - fromInclusive + 1).toLong()
            val offset = java.lang.Long.remainderUnsigned(state, span).toInt()
            val j = fromInclusive + offset
            swap(array, i, j)
        }
    }

    /**
     * Exact Kotlin port of Rust `balance()`:
     * Groups tracks by `primaryArtistKey` in their already-randomized order, uses a max-heap
     * of `(remainingCount, groupId)`, and withholds the previously placed artist for one turn
     * whenever any other artist remains.
     */
    private fun balance(tracks: List<Track>, order: IntArray, fromInclusive: Int) {
        val groups = ArrayList<ArrayList<Int>>()
        val artistToGroup = HashMap<String, Int>()
        var previousGroup = 0

        for (position in fromInclusive until order.size) {
            val trackIndex = order[position]
            val artistKey = tracks[trackIndex].primaryArtistKey
            val groupId = artistToGroup.getOrPut(artistKey) {
                val id = groups.size
                groups.add(ArrayList())
                id
            }
            if (position == fromInclusive) {
                previousGroup = groupId
            } else {
                groups[groupId].add(trackIndex)
            }
        }

        // Max-heap matching Rust's BinaryHeap<(usize, usize)> tuple ordering: count desc, then groupId desc.
        val heap = PriorityQueue<ArtistBucket> { a, b ->
            val byCount = b.remaining.compareTo(a.remaining)
            if (byCount != 0) byCount else b.groupId.compareTo(a.groupId)
        }

        for (groupId in groups.indices) {
            val count = groups[groupId].size
            if (groupId != previousGroup && count > 0) {
                heap.add(ArtistBucket(count, groupId))
            }
        }

        for (slot in (fromInclusive + 1) until order.size) {
            val chosenGroup = heap.poll()?.groupId ?: previousGroup
            if (chosenGroup != previousGroup && groups[previousGroup].isNotEmpty()) {
                heap.add(ArtistBucket(groups[previousGroup].size, previousGroup))
            }
            val bucket = groups[chosenGroup]
            order[slot] = bucket.removeAt(bucket.lastIndex)
            previousGroup = chosenGroup
        }
    }

    /**
     * Exact Kotlin port of Rust `ShuffleMode::Fresh` single-pass partition:
     * `recentUris` is ordered newest-first (index 0 = most recently played).
     * Unplayed tracks stay at the front in their random order; recently played tracks move
     * to the tail sorted oldest-played first, most-recently-played last.
     */
    private fun applyFreshPartition(
        tracks: List<Track>,
        order: IntArray,
        fromInclusive: Int,
        recentUris: List<String>,
    ) {
        val limitedRecent = recentUris.take(FRESH_HISTORY_LIMIT)
        val rank = HashMap<String, Int>(limitedRecent.size)
        for (i in limitedRecent.indices) {
            val uri = limitedRecent[i]
            // Keep first (most recent) rank for duplicate URIs, matching Rust `.or_insert(HISTORY_LIMIT - i)`.
            rank.putIfAbsent(uri, FRESH_HISTORY_LIMIT - i)
        }

        val recentEntries = ArrayList<RecentEntry>()
        var dest = fromInclusive + 1

        for (i in (fromInclusive + 1) until order.size) {
            val trackIndex = order[i]
            val ageRank = rank[tracks[trackIndex].uri]
            if (ageRank != null) {
                recentEntries.add(RecentEntry(ageRank, trackIndex))
            } else {
                order[dest] = trackIndex
                dest++
            }
        }

        recentEntries.sortBy { it.ageRank }
        for (entry in recentEntries) {
            order[dest] = entry.trackIndex
            dest++
        }
    }

    /**
     * Matches Rust `QueueModel::preserve_album_transition`.
     * When Smart Crossfade is enabled and shuffle is off, consecutive tracks from the same album
     * play gaplessly without overlapping.
     */
    fun shouldPreserveAlbumTransition(
        current: Track,
        next: Track,
        smartCrossfade: Boolean,
        shuffleEnabled: Boolean,
        contextUri: String,
        isFromContext: Boolean,
        nextIsImmediateContextTrack: Boolean,
    ): Boolean {
        if (!smartCrossfade || shuffleEnabled) return false
        if (contextUri.startsWith("spotify:album:") && isFromContext && nextIsImmediateContextTrack) {
            return true
        }
        val a = current.album ?: return false
        val b = next.album ?: return false
        return a.uri.isNotEmpty() &&
            a.uri == b.uri &&
            current.trackNumber > 0 &&
            current.discNumber == next.discNumber &&
            current.trackNumber + 1 == next.trackNumber
    }

    /**
     * Computes effective crossfade duration matching Rust `QueueModel::next_transition`.
     * Returns `0L` when crossfade should be bypassed (episodes, smart album transitions, too short).
     */
    fun computeCrossfadeMs(
        current: Track,
        next: Track,
        configuredCrossfadeMs: Long,
        smartCrossfade: Boolean,
        shuffleEnabled: Boolean,
        contextUri: String = "",
        isFromContext: Boolean = true,
        nextIsImmediateContextTrack: Boolean = false,
    ): Long {
        if (current.durationMs <= 0L || current.isEpisode || next.isEpisode) return 0L
        if (shouldPreserveAlbumTransition(
                current = current,
                next = next,
                smartCrossfade = smartCrossfade,
                shuffleEnabled = shuffleEnabled,
                contextUri = contextUri,
                isFromContext = isFromContext,
                nextIsImmediateContextTrack = nextIsImmediateContextTrack,
            )
        ) {
            return 0L
        }
        val clamped = configuredCrossfadeMs.coerceIn(0L, MAX_CROSSFADE_MS)
        val room = if (next.durationMs <= 0L) current.durationMs else minOf(current.durationMs, next.durationMs)
        val length = minOf(clamped, room / 3L)
        return if (length >= MIN_CROSSFADE_MS) length else 0L
    }

    private fun swap(array: IntArray, i: Int, j: Int) {
        val tmp = array[i]
        array[i] = array[j]
        array[j] = tmp
    }

    private data class ArtistBucket(val remaining: Int, val groupId: Int)
    private data class RecentEntry(val ageRank: Int, val trackIndex: Int)
}
