package com.mystify.android.core.database

import androidx.room.TypeConverter
import com.mystify.android.core.model.AudioDeviceType
import com.mystify.android.core.model.EqEffect
import com.mystify.android.core.model.RepeatMode
import com.mystify.android.core.model.ThemeSkin
import com.mystify.android.core.model.VolumeLevel

class MystifyConverters {
    @TypeConverter
    fun fromRepeatMode(value: RepeatMode): String = value.name

    @TypeConverter
    fun toRepeatMode(value: String): RepeatMode =
        RepeatMode.entries.firstOrNull { it.name == value } ?: RepeatMode.OFF

    @TypeConverter
    fun fromAudioDeviceType(value: AudioDeviceType): String = value.name

    @TypeConverter
    fun toAudioDeviceType(value: String): AudioDeviceType =
        AudioDeviceType.entries.firstOrNull { it.name == value } ?: AudioDeviceType.OTHER

    @TypeConverter
    fun fromVolumeLevel(value: VolumeLevel): String = value.name

    @TypeConverter
    fun toVolumeLevel(value: String): VolumeLevel =
        VolumeLevel.entries.firstOrNull { it.name == value } ?: VolumeLevel.NORMAL

    @TypeConverter
    fun fromEqEffect(value: EqEffect): String = value.name

    @TypeConverter
    fun toEqEffect(value: String): EqEffect =
        EqEffect.entries.firstOrNull { it.name == value } ?: EqEffect.NONE

    @TypeConverter
    fun fromThemeSkin(value: ThemeSkin?): String? = value?.name

    @TypeConverter
    fun toThemeSkin(value: String?): ThemeSkin? =
        value?.let { name -> ThemeSkin.entries.firstOrNull { it.name == name } }
}
