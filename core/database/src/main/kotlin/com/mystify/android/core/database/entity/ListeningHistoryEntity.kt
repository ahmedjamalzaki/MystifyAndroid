package com.mystify.android.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local account-scoped listening play record (supports up to 100,000 retained entries).
 * Stores `localDay` (epoch day in listener's timezone at play time) and `localMinute` (0..1439)
 * so timeline and calendar stats remain accurate even if the user later changes timezones.
 */
@Entity(
    tableName = "listening_history",
    indices = [
        Index(value = ["accountKey", "startedAtMs"]),
        Index(value = ["accountKey", "localDay"]),
        Index(value = ["accountKey", "trackUri"]),
        Index(value = ["accountKey", "skipped"]),
    ],
)
data class ListeningHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountKey: String,
    val startedAtMs: Long,
    val localDay: Long,
    val localMinute: Int,
    val trackUri: String,
    val title: String,
    val artistsJson: String,
    val artistNames: String,
    val durationMs: Long,
    val explicit: Boolean,
    val sourceLabel: String,
    val playlistUri: String? = null,
    val heardMs: Long = 0L,
    val skipped: Boolean = false,
)
