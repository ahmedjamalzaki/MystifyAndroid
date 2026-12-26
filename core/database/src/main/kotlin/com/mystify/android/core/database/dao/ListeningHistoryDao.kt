package com.mystify.android.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mystify.android.core.database.entity.ListeningHistoryEntity
import kotlinx.coroutines.flow.Flow

data class PeriodSummaryTuple(
    val totalHeardMs: Long,
    val totalPlays: Long,
    val totalSkips: Long,
)

data class RankedTrackTuple(
    val trackUri: String,
    val title: String,
    val artistNames: String,
    val playCount: Long,
    val totalHeardMs: Long,
)

data class RankedPlaylistTuple(
    val playlistUri: String,
    val sourceLabel: String,
    val playCount: Long,
)

data class DailyListeningTuple(
    val localDay: Long,
    val totalHeardMs: Long,
    val playCount: Long,
)

@Dao
interface ListeningHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ListeningHistoryEntity): Long

    @Query(
        """
        UPDATE listening_history
        SET heardMs = :heardMs, skipped = :skipped
        WHERE id = :id
        """,
    )
    suspend fun updateProgress(id: Long, heardMs: Long, skipped: Boolean)

    @Query(
        """
        SELECT * FROM listening_history
        WHERE accountKey = :accountKey
        ORDER BY startedAtMs DESC, id DESC
        LIMIT :limit
        """,
    )
    fun observeTimeline(accountKey: String, limit: Int = 500): Flow<List<ListeningHistoryEntity>>

    @Query(
        """
        SELECT * FROM listening_history
        WHERE accountKey = :accountKey AND localDay = :localDay
        ORDER BY localMinute DESC, startedAtMs DESC
        """,
    )
    fun observeDayPlays(accountKey: String, localDay: Long): Flow<List<ListeningHistoryEntity>>

    /**
     * Feeds [com.mystify.android.core.domain.shuffle.ShuffleEngine] for `ShuffleMode.FRESH`
     * without loading the full 100k history into RAM.
     */
    @Query(
        """
        SELECT trackUri FROM listening_history
        WHERE accountKey = :accountKey
        ORDER BY startedAtMs DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentTrackUris(accountKey: String, limit: Int = 200): List<String>

    @Query(
        """
        SELECT
            COALESCE(SUM(heardMs), 0) AS totalHeardMs,
            COALESCE(SUM(CASE WHEN skipped = 0 THEN 1 ELSE 0 END), 0) AS totalPlays,
            COALESCE(SUM(CASE WHEN skipped = 1 THEN 1 ELSE 0 END), 0) AS totalSkips
        FROM listening_history
        WHERE accountKey = :accountKey AND localDay BETWEEN :fromDay AND :toDay
        """,
    )
    suspend fun getPeriodSummary(accountKey: String, fromDay: Long, toDay: Long): PeriodSummaryTuple

    @Query(
        """
        SELECT trackUri, title, artistNames, COUNT(*) AS playCount, COALESCE(SUM(heardMs), 0) AS totalHeardMs
        FROM listening_history
        WHERE accountKey = :accountKey
          AND localDay BETWEEN :fromDay AND :toDay
          AND skipped = 0
        GROUP BY trackUri
        ORDER BY playCount DESC, title ASC
        LIMIT :limit
        """,
    )
    suspend fun getTopTracks(
        accountKey: String,
        fromDay: Long,
        toDay: Long,
        limit: Int = 5,
    ): List<RankedTrackTuple>

    @Query(
        """
        SELECT playlistUri, sourceLabel, COUNT(*) AS playCount
        FROM listening_history
        WHERE accountKey = :accountKey
          AND localDay BETWEEN :fromDay AND :toDay
          AND skipped = 0
          AND playlistUri IS NOT NULL
        GROUP BY playlistUri
        ORDER BY playCount DESC, sourceLabel ASC
        LIMIT :limit
        """,
    )
    suspend fun getTopPlaylists(
        accountKey: String,
        fromDay: Long,
        toDay: Long,
        limit: Int = 5,
    ): List<RankedPlaylistTuple>

    @Query(
        """
        SELECT localDay, COALESCE(SUM(heardMs), 0) AS totalHeardMs, COUNT(*) AS playCount
        FROM listening_history
        WHERE accountKey = :accountKey AND localDay BETWEEN :fromDay AND :toDay
        GROUP BY localDay
        ORDER BY localDay ASC
        """,
    )
    suspend fun getDailyListeningMs(
        accountKey: String,
        fromDay: Long,
        toDay: Long,
    ): List<DailyListeningTuple>

    /** Enforces the 100,000-entry retention cap per account (matching Rust `KEEP = 100_000`). */
    @Query(
        """
        DELETE FROM listening_history
        WHERE accountKey = :accountKey
          AND id NOT IN (
              SELECT id FROM listening_history
              WHERE accountKey = :accountKey
              ORDER BY startedAtMs DESC, id DESC
              LIMIT :keep
          )
        """,
    )
    suspend fun pruneToLimit(accountKey: String, keep: Int = MAX_RETAINED_PLAYS)

    @Query("DELETE FROM listening_history WHERE accountKey = :accountKey")
    suspend fun clearForAccount(accountKey: String)

    companion object {
        const val MAX_RETAINED_PLAYS = 100_000
    }
}
