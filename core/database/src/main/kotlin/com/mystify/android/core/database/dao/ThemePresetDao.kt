package com.mystify.android.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mystify.android.core.database.entity.ThemePresetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ThemePresetDao {

    @Query("SELECT * FROM theme_presets ORDER BY isBuiltIn DESC, name ASC")
    fun observeAll(): Flow<List<ThemePresetEntity>>

    @Query("SELECT * FROM theme_presets WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ThemePresetEntity?

    @Upsert
    suspend fun upsert(preset: ThemePresetEntity)

    @Upsert
    suspend fun upsertAll(presets: List<ThemePresetEntity>)

    @Query("DELETE FROM theme_presets WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustomById(id: String)
}
