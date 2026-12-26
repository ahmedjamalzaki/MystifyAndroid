package com.mystify.android.core.database.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * Temporarily hidden track (e.g. 1, 7, or 30 days) skipped automatically during playback.
 */
@Entity(
    tableName = "snoozed_tracks",
    primaryKeys = ["accountKey", "trackUri"],
    indices = [
        Index(value = ["expiresAtMs"]),
    ],
)
data class SnoozedTrackEntity(
    val accountKey: String,
    val trackUri: String,
    val trackTitle: String,
    val artistNames: String,
    val snoozedAtMs: Long,
    val expiresAtMs: Long,
)
