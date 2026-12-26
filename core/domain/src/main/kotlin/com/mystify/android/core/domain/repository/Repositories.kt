package com.mystify.android.core.domain.repository

import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.SavedSessionSnapshot
import com.mystify.android.core.model.SnoozedTrack
import com.mystify.android.core.model.Track
import kotlinx.coroutines.flow.Flow

interface SnoozeRepository {
    fun observeActiveSnoozes(accountKey: String): Flow<List<SnoozedTrack>>
    suspend fun getActiveSnoozedUris(accountKey: String): Set<String>
    suspend fun snoozeTrack(accountKey: String, track: Track, days: Int)
    suspend fun unsnoozeTrack(accountKey: String, trackUri: String)
    suspend fun purgeExpired()
}

interface SessionRepository {
    fun observeSavedSessions(accountKey: String): Flow<List<SavedSessionSnapshot>>
    suspend fun saveSession(accountKey: String, snapshot: SavedSessionSnapshot): Long
    suspend fun getSession(sessionId: Long): SavedSessionSnapshot?
    suspend fun deleteSession(sessionId: Long)
    suspend fun clearSessions(accountKey: String)
}

interface DeviceAudioProfileRepository {
    fun observeAllProfiles(): Flow<List<DeviceAudioProfile>>
    fun observeProfile(deviceId: String): Flow<DeviceAudioProfile?>
    suspend fun getProfile(deviceId: String): DeviceAudioProfile?
    suspend fun saveProfile(profile: DeviceAudioProfile)
    suspend fun deleteProfile(deviceId: String)
}

interface ListeningHistoryRepository {
    suspend fun getRecentTrackUris(accountKey: String, limit: Int = 200): List<String>
}
