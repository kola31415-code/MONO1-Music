package com.mono.music

import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val audioPlayer = ExoPlayer.Builder(this).build().apply {
            // Prefer hardware audio offload when this device and format support it.
            // Keep gapless transitions as a requirement; unsupported devices fall back
            // to the normal ExoPlayer audio path without blocking playback.
            val offloadPreferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(
                    TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                )
                .setIsGaplessSupportRequired(true)
                .build()
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setAudioOffloadPreferences(offloadPreferences)
                .build()
        }
        val callback = object : MediaSession.Callback {
            override fun onConnectAsync(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ) = Futures.immediateFuture(
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailablePlayerCommands(
                        if (controller.packageName == packageName) {
                            // The app's own UI must be allowed to set a playlist,
                            // prepare it and start playback. Without these commands
                            // the play button appears connected but cannot start a track.
                            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                        } else {
                            // Keep external/platform controllers (including watches)
                            // restricted to playback, seeking and read-only metadata.
                            Player.Commands.Builder()
                                .add(Player.COMMAND_PLAY_PAUSE)
                                .add(Player.COMMAND_SEEK_TO_NEXT)
                                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                                .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                                .add(Player.COMMAND_GET_TIMELINE)
                                .add(Player.COMMAND_GET_METADATA)
                                .build()
                        }
                    )
                    .setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    )
                    .build()
            )
        }

        mediaSession = MediaSession.Builder(this, audioPlayer)
            .setCallback(callback)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        mediaSession?.let { session ->
            session.release()
            session.player.release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
