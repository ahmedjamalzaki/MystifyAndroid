package com.mystify.android.core.database.repository

import com.mystify.android.core.database.dao.ListeningHistoryDao
import com.mystify.android.core.domain.repository.ListeningHistoryRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomListeningHistoryRepository @Inject constructor(
    private val dao: ListeningHistoryDao,
) : ListeningHistoryRepository {

    override suspend fun getRecentTrackUris(accountKey: String, limit: Int): List<String> =
        dao.getRecentTrackUris(accountKey = accountKey, limit = limit)
}
