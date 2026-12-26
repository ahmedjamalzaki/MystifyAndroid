package com.mystify.android.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mystify.android.core.database.entity.SnoozedTrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SnoozedTrackDao {

    @Query(
        """
        SELECT * FROM snoozed_tracks
        WHERE accountKey = :accountKey AND expiresAtMs > :nowMs
        ORDER BY expiresAtMs ASC
        """,
    )
    fun observeActive(accountKey: String, nowMs: Long): Flow<List<SnoozedTrackEntity>>

    @Query(
        """
        SELECT trackUri FROM snoozed_tracks
        WHERE accountKey = :accountKey AND expiresAtMs > :nowMs
        """,
    )
    suspend fun getActiveUris(accountKey: String, nowMs: Long): List<String>

    @Upsert
    suspend fun upsert(snoozedTrack: SnoozedTrackEntity)

    @Query("DELETE FROM snoozed_tracks WHERE accountKey = :accountKey AND trackUri = :trackUri")
    suspend fun unsnooze(accountKey: String, trackUri: String)

    @Query("DELETE FROM snoozed_tracks WHERE expiresAtMs <= :nowMs")
    suspend fun purgeExpired(nowMs: Long)
}
