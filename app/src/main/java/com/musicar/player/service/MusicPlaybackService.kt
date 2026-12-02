package com.musicar.player.service

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MusicPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        updateSessionId(player.audioSessionId)

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                updateSessionId(audioSessionId)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateSessionId(player.audioSessionId)
            }
        })

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        _audioSessionIdFlow.value = 0
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUDIO_URI = "extra_audio_uri"
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_LRC_PATH = "extra_lrc_path"
        const val EXTRA_LRC_URI = "extra_lrc_uri"

        private val _audioSessionIdFlow = MutableStateFlow(0)
        val audioSessionIdFlow = _audioSessionIdFlow.asStateFlow()

        private fun updateSessionId(sessionId: Int) {
            if (sessionId > 0) {
                _audioSessionIdFlow.value = sessionId
            }
        }
    }
}
