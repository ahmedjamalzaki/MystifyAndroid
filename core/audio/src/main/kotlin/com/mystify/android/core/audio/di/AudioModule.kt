package com.mystify.android.core.audio.di

import com.mystify.android.core.audio.provider.LocalAudioStreamProvider
import com.mystify.android.core.domain.audio.AudioStreamProvider
import com.mystify.android.core.domain.audio.CompositeAudioStreamProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AudioModule {

    /**
     * Provides the composite stream resolver. Additional providers (e.g. preview clips,
     * direct stream resolver, or Spotify App Remote fallback) can be registered here
     * without touching ExoPlayer or UI layers.
     */
    @Provides
    @Singleton
    fun provideAudioStreamProvider(
        localProvider: LocalAudioStreamProvider,
    ): AudioStreamProvider = CompositeAudioStreamProvider(
        providers = listOf(localProvider),
    )
}
