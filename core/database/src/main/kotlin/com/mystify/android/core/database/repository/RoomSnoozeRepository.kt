package com.mystify.android.core.database.repository

import com.mystify.android.core.database.dao.SnoozedTrackDao
import com.mystify.android.core.database.entity.SnoozedTrackEntity
import com.mystify.android.core.domain.repository.SnoozeRepository
import com.mystify.android.core.model.SnoozedTrack
import com.mystify.android.core.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomSnoozeRepository @Inject constructor(
    private val dao: SnoozedTrackDao,
) : SnoozeRepository {

    override fun observeActiveSnoozes(accountKey: String): Flow<List<SnoozedTrack>> =
        dao.observeActive(accountKey, System.currentTimeMillis())
            .map { list -> list.map { it.toDomain() } }

    override suspend fun getActiveSnoozedUris(accountKey: String): Set<String> =
        dao.getActiveUris(accountKey, System.currentTimeMillis()).toSet()

    override suspend fun snoozeTrack(accountKey: String, track: Track, days: Int) {
        val nowMs = System.currentTimeMillis()
        val safeDays = days.coerceIn(1, MAX_SNOOZE_DAYS)
        val expiresAtMs = nowMs + safeDays * MILLIS_PER_DAY
        dao.upsert(
            SnoozedTrackEntity(
                accountKey = accountKey,
                trackUri = track.uri,
                trackTitle = track.title,
                artistNames = track.displayArtists,
                snoozedAtMs = nowMs,
                expiresAtMs = expiresAtMs,
            ),
        )
    }

    override suspend fun unsnoozeTrack(accountKey: String, trackUri: String) {
        dao.unsnooze(accountKey, trackUri)
    }

    override suspend fun purgeExpired() {
        dao.purgeExpired(System.currentTimeMillis())
    }

    private fun SnoozedTrackEntity.toDomain(): SnoozedTrack = SnoozedTrack(
        accountKey = accountKey,
        trackUri = trackUri,
        trackTitle = trackTitle,
        artistNames = artistNames,
        snoozedAtMs = snoozedAtMs,
        expiresAtMs = expiresAtMs,
    )

    companion object {
        private const val MAX_SNOOZE_DAYS = 30
        private const val MILLIS_PER_DAY = 86_400_000L
    }
}
