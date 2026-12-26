package com.mystify.android.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mystify.android.core.database.entity.DeviceAudioProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceAudioProfileDao {

    @Query("SELECT * FROM device_audio_profiles ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<DeviceAudioProfileEntity>>

    @Query("SELECT * FROM device_audio_profiles WHERE deviceId = :deviceId LIMIT 1")
    fun observeByDeviceId(deviceId: String): Flow<DeviceAudioProfileEntity?>

    @Query("SELECT * FROM device_audio_profiles WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getByDeviceId(deviceId: String): DeviceAudioProfileEntity?

    @Upsert
    suspend fun upsert(profile: DeviceAudioProfileEntity)

    @Query("DELETE FROM device_audio_profiles WHERE deviceId = :deviceId")
    suspend fun deleteByDeviceId(deviceId: String)
}
