package com.mystify.android.core.database.di

import android.content.Context
import androidx.room.Room
import com.mystify.android.core.database.MystifyDatabase
import com.mystify.android.core.database.dao.DeviceAudioProfileDao
import com.mystify.android.core.database.dao.ListeningHistoryDao
import com.mystify.android.core.database.dao.SavedSessionDao
import com.mystify.android.core.database.dao.SnoozedTrackDao
import com.mystify.android.core.database.dao.ThemePresetDao
import com.mystify.android.core.database.repository.RoomDeviceAudioProfileRepository
import com.mystify.android.core.database.repository.RoomListeningHistoryRepository
import com.mystify.android.core.database.repository.RoomSessionRepository
import com.mystify.android.core.database.repository.RoomSnoozeRepository
import com.mystify.android.core.domain.repository.DeviceAudioProfileRepository
import com.mystify.android.core.domain.repository.ListeningHistoryRepository
import com.mystify.android.core.domain.repository.SessionRepository
import com.mystify.android.core.domain.repository.SnoozeRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideMystifyDatabase(
        @ApplicationContext context: Context,
    ): MystifyDatabase = Room.databaseBuilder(
        context,
        MystifyDatabase::class.java,
        MystifyDatabase.DATABASE_NAME,
    ).build()

    @Provides
    fun provideListeningHistoryDao(db: MystifyDatabase): ListeningHistoryDao =
        db.listeningHistoryDao()

    @Provides
    fun provideSavedSessionDao(db: MystifyDatabase): SavedSessionDao =
        db.savedSessionDao()

    @Provides
    fun provideDeviceAudioProfileDao(db: MystifyDatabase): DeviceAudioProfileDao =
        db.deviceAudioProfileDao()

    @Provides
    fun provideThemePresetDao(db: MystifyDatabase): ThemePresetDao =
        db.themePresetDao()

    @Provides
    fun provideSnoozedTrackDao(db: MystifyDatabase): SnoozedTrackDao =
        db.snoozedTrackDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindSnoozeRepository(
        impl: RoomSnoozeRepository,
    ): SnoozeRepository

    @Binds
    @Singleton
    abstract fun bindSessionRepository(
        impl: RoomSessionRepository,
    ): SessionRepository

    @Binds
    @Singleton
    abstract fun bindDeviceAudioProfileRepository(
        impl: RoomDeviceAudioProfileRepository,
    ): DeviceAudioProfileRepository

    @Binds
    @Singleton
    abstract fun bindListeningHistoryRepository(
        impl: RoomListeningHistoryRepository,
    ): ListeningHistoryRepository
}
