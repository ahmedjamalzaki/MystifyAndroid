package com.mystify.android.core.audio.service

import android.content.ComponentName
import android.content.Context
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts and binds [MystifyPlaybackService] via Media3 [SessionToken] + [MediaController]
 * so `ExoPlayer`, `MystifyAudioProcessor`, and `DeviceAudioProfileCoordinator` stay active
 * in the foreground playback service across configuration changes and backgrounding.
 */
@OptIn(UnstableApi::class)
@Singleton
class PlaybackServiceConnector @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var controllerFuture: ListenableFuture<MediaController>? = null

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(
            context,
            ComponentName(context, MystifyPlaybackService::class.java),
        )
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({}, ContextCompat.getMainExecutor(context))
        controllerFuture = future
    }

    fun disconnect() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }
}
