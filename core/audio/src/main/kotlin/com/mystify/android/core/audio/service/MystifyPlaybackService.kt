package com.mystify.android.core.audio.service

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.mystify.android.core.audio.controller.MystifyPlaybackController
import com.mystify.android.core.audio.device.DeviceAudioProfileCoordinator
import com.mystify.android.core.audio.dsp.MystifyAudioProcessor
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Background playback service backed by Media3 `ExoPlayer` with our custom
 * pure-Kotlin [MystifyAudioProcessor], per-device profile coordinator, and
 * [MystifyPlaybackController] attached.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class MystifyPlaybackService : MediaSessionService() {

    @Inject
    lateinit var audioProcessor: MystifyAudioProcessor

    @Inject
    lateinit var profileCoordinator: DeviceAudioProfileCoordinator

    @Inject
    lateinit var playbackController: MystifyPlaybackController

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        profileCoordinator.start()

        val renderersFactory = MystifyRenderersFactory(this, audioProcessor)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        playbackController.attachPlayer(player)
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        playbackController.detachPlayer()
        profileCoordinator.stop()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    private class MystifyRenderersFactory(
        context: Context,
        private val customProcessor: MystifyAudioProcessor,
    ) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(customProcessor))
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }
}
