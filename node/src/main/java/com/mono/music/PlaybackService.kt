package com.mono.music

import androidx.media3.common.Player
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

        val audioPlayer = ExoPlayer.Builder(this).build()
        val callback = object : MediaSession.Callback {
            override fun onConnectAsync(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ) = Futures.immediateFuture(
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    // Third-party/platform controllers (including watch controls) are
                    // untrusted by default and otherwise receive read-only access.
                    // Expose only the standard playback and metadata commands they need.
                    .setAvailablePlayerCommands(
                        Player.Commands.Builder()
                            .add(Player.COMMAND_PLAY_PAUSE)
                            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                            .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                            .add(Player.COMMAND_GET_TIMELINE)
                            .add(Player.COMMAND_GET_METADATA)
                            .build()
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
