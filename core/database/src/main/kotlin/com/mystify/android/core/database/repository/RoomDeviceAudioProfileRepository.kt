package com.mystify.android.core.database.repository

import com.mystify.android.core.database.dao.DeviceAudioProfileDao
import com.mystify.android.core.database.entity.DeviceAudioProfileEntity
import com.mystify.android.core.domain.repository.DeviceAudioProfileRepository
import com.mystify.android.core.model.DeviceAudioProfile
import com.mystify.android.core.model.EqConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomDeviceAudioProfileRepository @Inject constructor(
    private val dao: DeviceAudioProfileDao,
    private val json: Json,
) : DeviceAudioProfileRepository {

    override fun observeAllProfiles(): Flow<List<DeviceAudioProfile>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeProfile(deviceId: String): Flow<DeviceAudioProfile?> =
        dao.observeByDeviceId(deviceId).map { it?.toDomain() }

    override suspend fun getProfile(deviceId: String): DeviceAudioProfile? =
        dao.getByDeviceId(deviceId)?.toDomain()

    override suspend fun saveProfile(profile: DeviceAudioProfile) {
        dao.upsert(profile.toEntity())
    }

    override suspend fun deleteProfile(deviceId: String) {
        dao.deleteByDeviceId(deviceId)
    }

    private fun DeviceAudioProfile.toEntity(): DeviceAudioProfileEntity {
        val cleanEq = eqConfig.sanitized()
        return DeviceAudioProfileEntity(
            deviceId = deviceId,
            deviceName = deviceName,
            deviceType = deviceType,
            volume = volume.coerceIn(0f, 1.5f),
            lastUnmutedVolume = lastUnmutedVolume?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(1.5f),
            normalizeEnabled = normalizeEnabled,
            volumeLevel = volumeLevel,
            eqEnabled = cleanEq.enabled,
            eqProMode = cleanEq.proMode,
            eqGainsJson = json.encodeToString(cleanEq.gainsDb),
            eqPreampDb = cleanEq.preampDb,
            eqEffect = cleanEq.effect,
            eqPresetName = eqPresetName,
            updatedAtMs = if (updatedAtMs > 0L) updatedAtMs else System.currentTimeMillis(),
        )
    }

    private fun DeviceAudioProfileEntity.toDomain(): DeviceAudioProfile {
        val decodedGains = runCatching {
            json.decodeFromString<List<Float>>(eqGainsJson)
        }.getOrElse { List(EqConfig.TOTAL_BANDS) { 0f } }
        val normalizedGains = List(EqConfig.TOTAL_BANDS) { idx ->
            decodedGains.getOrElse(idx) { 0f }
        }
        return DeviceAudioProfile(
            deviceId = deviceId,
            deviceName = deviceName,
            deviceType = deviceType,
            volume = volume,
            lastUnmutedVolume = lastUnmutedVolume,
            normalizeEnabled = normalizeEnabled,
            volumeLevel = volumeLevel,
            eqConfig = EqConfig(
                enabled = eqEnabled,
                proMode = eqProMode,
                gainsDb = normalizedGains,
                preampDb = eqPreampDb,
                effect = eqEffect,
            ).sanitized(),
            eqPresetName = eqPresetName,
            updatedAtMs = updatedAtMs,
        )
    }
}
