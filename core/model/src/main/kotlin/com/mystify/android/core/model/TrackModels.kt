package com.mystify.android.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ArtistRef(
    val uri: String,
    val name: String,
)

@Serializable
data class AlbumRef(
    val uri: String,
    val name: String,
    val coverUrl: String? = null,
)

@Serializable
data class Track(
    val uri: String,
    val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val artistNames: String = "",
    val album: AlbumRef? = null,
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val explicit: Boolean = false,
    val playable: Boolean = true,
    val isLocal: Boolean = false,
    val localContentUri: String? = null,
) {
    /**
     * Matches Mystify Rust `balance()` artist grouping key:
     * prefers the first artist's non-empty URI, otherwise falls back to `artistNames`.
     */
    val primaryArtistKey: String
        get() = artists.firstOrNull()?.uri?.ifEmpty { null } ?: artistNames

    val displayArtists: String
        get() = artistNames.ifBlank { artists.joinToString(", ") { it.name } }

    val isEpisode: Boolean
        get() = uri.startsWith("spotify:episode:")
}
