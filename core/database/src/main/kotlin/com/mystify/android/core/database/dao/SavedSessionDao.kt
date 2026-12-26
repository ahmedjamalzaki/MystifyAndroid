package com.mystify.android.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mystify.android.core.database.entity.SavedSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedSessionDao {

    @Query(
        """
        SELECT * FROM saved_sessions
        WHERE accountKey = :accountKey
        ORDER BY updatedAtMs DESC, id DESC
        LIMIT :limit
        """,
    )
    fun observeSessions(accountKey: String, limit: Int = SESSION_LIMIT): Flow<List<SavedSessionEntity>>

    @Query("SELECT * FROM saved_sessions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavedSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SavedSessionEntity): Long

    @Query("DELETE FROM saved_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** Retains only the most recent 5 sessions per account (matching Rust `SESSION_LIMIT = 5`). */
    @Query(
        """
        DELETE FROM saved_sessions
        WHERE accountKey = :accountKey
          AND id NOT IN (
              SELECT id FROM saved_sessions
              WHERE accountKey = :accountKey
              ORDER BY updatedAtMs DESC, id DESC
              LIMIT :keep
          )
        """,
    )
    suspend fun pruneToLimit(accountKey: String, keep: Int = SESSION_LIMIT)

    @Query("DELETE FROM saved_sessions WHERE accountKey = :accountKey")
    suspend fun clearForAccount(accountKey: String)

    companion object {
        const val SESSION_LIMIT = 5
    }
}
