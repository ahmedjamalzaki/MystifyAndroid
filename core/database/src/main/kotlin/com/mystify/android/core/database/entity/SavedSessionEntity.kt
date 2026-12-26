package com.mystify.android.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mystify.android.core.model.RepeatMode

/**
 * Stores one of the last 5 resumable playback sessions, mirroring Mystify Rust `Session`
 * (`crates/mystify-player/src/listening.rs`).
 */
@Entity(
    tableName = "saved_sessions",
    indices = [
        Index(value = ["accountKey", "updatedAtMs"]),
    ],
)
data class SavedSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountKey: String,
    val label: String,
    val contextUri: String,
    val currentTrackJson: String,
    val positionMs: Long,
    val contextTracksJson: String,
    val contextIndex: Int,
    val shuffleEnabled: Boolean,
    val shuffleOrderJson: String,
    val repeatMode: RepeatMode,
    val autoAdvance: Boolean,
    val isManualQueue: Boolean,
    val upNextJson: String,
    val autoplayTracksJson: String,
    val autoplayNext: Int,
    val autoplayCurrent: Int? = null,
    val updatedAtMs: Long,
)
