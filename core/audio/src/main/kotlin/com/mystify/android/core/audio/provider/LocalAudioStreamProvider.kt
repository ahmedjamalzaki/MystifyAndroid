package com.mystify.android.core.audio.provider

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.mystify.android.core.domain.audio.AudioStreamProvider
import com.mystify.android.core.domain.audio.ResolvedAudioSource
import com.mystify.android.core.model.AlbumRef
import com.mystify.android.core.model.ArtistRef
import com.mystify.android.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves local device audio tracks via Android `MediaStore` content URIs
 * so they play directly through ExoPlayer + [com.mystify.android.core.audio.dsp.MystifyAudioProcessor].
 */
@Singleton
class LocalAudioStreamProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : AudioStreamProvider {

    override val id: String = "local_media_store"

    override fun supports(track: Track): Boolean =
        track.isLocal ||
            track.localContentUri != null ||
            track.uri.startsWith("spotify:local:") ||
            track.uri.startsWith("content://")

    override suspend fun resolve(track: Track): Result<ResolvedAudioSource> = runCatching {
        val uriString = track.localContentUri
            ?: track.uri.takeIf { it.startsWith("content://") || it.startsWith("file://") }
            ?: error("Local track is missing a playable content URI: ${track.uri}")

        val mimeType = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.getType(android.net.Uri.parse(uriString))
            }.getOrNull()
        }
        ResolvedAudioSource.LocalFile(contentUri = uriString, mimeType = mimeType)
    }

    /**
     * Scans music files from `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` into domain [Track]s.
     * Caller must hold `READ_MEDIA_AUDIO` (API 33+) or `READ_EXTERNAL_STORAGE` (API <= 32).
     */
    suspend fun scanLocalTracks(): List<Track> = withContext(Dispatchers.IO) {
        val tracks = ArrayList<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            sortOrder,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    id,
                ).toString()
                val title = cursor.getString(titleCol).orEmpty().ifBlank { "Untitled" }
                val artist = cursor.getString(artistCol).orEmpty().ifBlank { "Unknown Artist" }
                val album = cursor.getString(albumCol).orEmpty()
                val albumId = cursor.getLong(albumIdCol)
                val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                val rawTrack = cursor.getInt(trackCol)
                val discNumber = (rawTrack / 1000).takeIf { it > 0 } ?: 1
                val trackNumber = rawTrack % 1000

                tracks.add(
                    Track(
                        uri = "spotify:local:device:$id:$durationMs",
                        title = title,
                        artists = listOf(ArtistRef(uri = "local:artist:$artist", name = artist)),
                        artistNames = artist,
                        album = if (album.isNotBlank()) {
                            AlbumRef(
                                uri = "local:album:$albumId",
                                name = album,
                                coverUrl = "content://media/external/audio/albumart/$albumId",
                            )
                        } else {
                            null
                        },
                        durationMs = durationMs,
                        trackNumber = trackNumber,
                        discNumber = discNumber,
                        playable = true,
                        isLocal = true,
                        localContentUri = contentUri,
                    ),
                )
            }
        }
        tracks
    }
}
