package com.mystify.android.core.database.repository

import com.mystify.android.core.database.dao.SavedSessionDao
import com.mystify.android.core.database.entity.SavedSessionEntity
import com.mystify.android.core.domain.repository.SessionRepository
import com.mystify.android.core.model.SavedSessionSnapshot
import com.mystify.android.core.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomSessionRepository @Inject constructor(
    private val dao: SavedSessionDao,
    private val json: Json,
) : SessionRepository {

    override fun observeSavedSessions(accountKey: String): Flow<List<SavedSessionSnapshot>> =
        dao.observeSessions(accountKey, SavedSessionDao.SESSION_LIMIT)
            .map { entities -> entities.mapNotNull { it.toDomainOrNull() } }

    override suspend fun saveSession(accountKey: String, snapshot: SavedSessionSnapshot): Long {
        if (!snapshot.isValid()) return -1L
        val entity = snapshot.toEntity(accountKey)
        val insertedId = dao.insert(entity)
        dao.pruneToLimit(accountKey, SavedSessionDao.SESSION_LIMIT)
        return insertedId
    }

    override suspend fun getSession(sessionId: Long): SavedSessionSnapshot? =
        dao.getById(sessionId)?.toDomainOrNull()

    override suspend fun deleteSession(sessionId: Long) {
        dao.deleteById(sessionId)
    }

    override suspend fun clearSessions(accountKey: String) {
        dao.clearForAccount(accountKey)
    }

    private fun SavedSessionSnapshot.toEntity(accountKey: String): SavedSessionEntity =
        SavedSessionEntity(
            id = id,
            accountKey = accountKey,
            label = label,
            contextUri = contextUri,
            currentTrackJson = json.encodeToString(currentTrack),
            positionMs = positionMs.coerceAtLeast(0L),
            contextTracksJson = json.encodeToString(contextTracks),
            contextIndex = contextIndex,
            shuffleEnabled = shuffleEnabled,
            shuffleOrderJson = json.encodeToString(shuffleOrder),
            repeatMode = repeatMode,
            autoAdvance = autoAdvance,
            isManualQueue = isManualQueue,
            upNextJson = json.encodeToString(upNext),
            autoplayTracksJson = json.encodeToString(autoplayTracks),
            autoplayNext = autoplayNext,
            autoplayCurrent = autoplayCurrent,
            updatedAtMs = if (updatedAtMs > 0L) updatedAtMs else System.currentTimeMillis(),
        )

    private fun SavedSessionEntity.toDomainOrNull(): SavedSessionSnapshot? = runCatching {
        val snapshot = SavedSessionSnapshot(
            id = id,
            accountKey = accountKey,
            label = label,
            contextUri = contextUri,
            currentTrack = json.decodeFromString<Track>(currentTrackJson),
            positionMs = positionMs,
            contextTracks = json.decodeFromString<List<Track>>(contextTracksJson),
            contextIndex = contextIndex,
            shuffleEnabled = shuffleEnabled,
            shuffleOrder = json.decodeFromString<List<Int>>(shuffleOrderJson),
            repeatMode = repeatMode,
            autoAdvance = autoAdvance,
            isManualQueue = isManualQueue,
            upNext = json.decodeFromString<List<Track>>(upNextJson),
            autoplayTracks = json.decodeFromString<List<Track>>(autoplayTracksJson),
            autoplayNext = autoplayNext,
            autoplayCurrent = autoplayCurrent,
            updatedAtMs = updatedAtMs,
        )
        snapshot.takeIf { it.isValid() }
    }.getOrNull()
}
