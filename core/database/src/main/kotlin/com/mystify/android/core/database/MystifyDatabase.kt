package com.mystify.android.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.mystify.android.core.database.dao.DeviceAudioProfileDao
import com.mystify.android.core.database.dao.ListeningHistoryDao
import com.mystify.android.core.database.dao.SavedSessionDao
import com.mystify.android.core.database.dao.SnoozedTrackDao
import com.mystify.android.core.database.dao.ThemePresetDao
import com.mystify.android.core.database.entity.DeviceAudioProfileEntity
import com.mystify.android.core.database.entity.ListeningHistoryEntity
import com.mystify.android.core.database.entity.SavedSessionEntity
import com.mystify.android.core.database.entity.SnoozedTrackEntity
import com.mystify.android.core.database.entity.ThemePresetEntity

@Database(
    entities = [
        ListeningHistoryEntity::class,
        SavedSessionEntity::class,
        DeviceAudioProfileEntity::class,
        ThemePresetEntity::class,
        SnoozedTrackEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(MystifyConverters::class)
abstract class MystifyDatabase : RoomDatabase() {
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun savedSessionDao(): SavedSessionDao
    abstract fun deviceAudioProfileDao(): DeviceAudioProfileDao
    abstract fun themePresetDao(): ThemePresetDao
    abstract fun snoozedTrackDao(): SnoozedTrackDao

    companion object {
        const val DATABASE_NAME = "mystify.db"
    }
}
