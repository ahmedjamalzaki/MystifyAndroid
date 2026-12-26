package com.mystify.android.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.mystify.android.core.model.ThemeSkin

/**
 * Persists built-in and user-created theme presets, including corner radii,
 * Liquid Glass blur/opacity, and optional custom wallpaper configuration.
 */
@Entity(tableName = "theme_presets")
data class ThemePresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isBuiltIn: Boolean,
    val preferredSkin: ThemeSkin? = null,
    val baseColor: Long,
    val panelColor: Long,
    val raisedColor: Long,
    val hoverColor: Long,
    val textColor: Long,
    val mutedColor: Long,
    val accentColor: Long,
    val bgTopColor: Long? = null,
    val bgBottomColor: Long? = null,
    val bgGlowColor: Long? = null,
    val panelRadiusDp: Float = 24f,
    val cardRadiusDp: Float = 18f,
    val buttonRadiusDp: Float = 14f,
    val coverRadiusDp: Float = 12f,
    val blurRadiusDp: Float = 24f,
    val glassOpacity: Float = 0.16f,
    val wallpaperUri: String? = null,
    val wallpaperDim: Float = 0.45f,
    val updatedAtMs: Long,
)
