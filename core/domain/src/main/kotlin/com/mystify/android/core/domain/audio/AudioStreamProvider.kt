package com.mystify.android.core.domain.audio

import com.mystify.android.core.model.Track

/**
 * Abstract audio source resolved for a [Track].
 * Decouples Spotify metadata/UI from the underlying playable source so ExoPlayer
 * and its custom [BaseAudioProcessor] DSP pipeline stay provider-agnostic.
 */
sealed interface ResolvedAudioSource {
    data class LocalFile(
        val contentUri: String,
        val mimeType: String? = null,
    ) : ResolvedAudioSource

    data class DirectStream(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    ) : ResolvedAudioSource

    data class PreviewClip(
        val url: String,
        val startMs: Long = 0L,
        val durationMs: Long = 20_000L,
    ) : ResolvedAudioSource

    /** Fallback delegation target when streaming requires the official Spotify app. */
    data class ExternalAppRemote(
        val spotifyUri: String,
    ) : ResolvedAudioSource
}

interface AudioStreamProvider {
    val id: String
    fun supports(track: Track): Boolean
    suspend fun resolve(track: Track): Result<ResolvedAudioSource>
}

class UnsupportedTrackSourceException(
    trackUri: String,
) : IllegalStateException("No AudioStreamProvider supports track: $trackUri")

/**
 * Resolves tracks across registered providers in priority order.
 */
class CompositeAudioStreamProvider(
    private val providers: List<AudioStreamProvider>,
) : AudioStreamProvider {
    override val id: String = "composite"

    override fun supports(track: Track): Boolean = providers.any { it.supports(track) }

    override suspend fun resolve(track: Track): Result<ResolvedAudioSource> {
        val provider = providers.firstOrNull { it.supports(track) }
            ?: return Result.failure(UnsupportedTrackSourceException(track.uri))
        return provider.resolve(track)
    }
}
