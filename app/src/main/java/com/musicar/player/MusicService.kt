package com.musicar.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaPlayer
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

class MusicService : Service() {

    private val binder = MusicBinder()
    private var mediaPlayer: MediaPlayer? = null
    private var songs = mutableListOf<Song>()
    private var currentIndex = -1
    private var isPlaying = false
    private val handler = Handler(Looper.getMainLooper())

    var onSongChanged: ((Int) -> Unit)? = null
    var onProgress: ((Int, Int) -> Unit)? = null
    var onCompletion: (() -> Unit)? = null

    inner class MusicBinder : Binder() {
        fun getService(): MusicService = this@MusicService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, buildNotification("Musicar Player", "Siap memutar musik"))
    }

    fun playSong(list: List<Song>, index: Int) {
        songs = list.toMutableList()
        currentIndex = index
        playCurrent()
    }

    fun togglePlayPause() {
        if (currentIndex < 0) return
        val mp = mediaPlayer ?: return
        if (isPlaying) {
            mp.pause(); isPlaying = false
        } else {
            mp.start(); isPlaying = true
        }
        updateNotification()
    }

    fun playNext() {
        if (songs.isEmpty()) return
        currentIndex = (currentIndex + 1) % songs.size
        playCurrent()
    }

    fun playPrevious() {
        if (songs.isEmpty()) return
        currentIndex = if (currentIndex - 1 < 0) songs.size - 1 else currentIndex - 1
        playCurrent()
    }

    fun seekTo(position: Int) = mediaPlayer?.seekTo(position)

    fun currentSong(): Song? = if (currentIndex in songs.indices) songs[currentIndex] else null

    private fun playCurrent() {
        val song = currentSong() ?: return
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(song.path)
            setOnPreparedListener {
                start()
                isPlaying = true
                onSongChanged?.invoke(currentIndex)
                updateNotification()
                postProgress()
            }
            setOnCompletionListener {
                isPlaying = false
                onCompletion?.invoke()
                playNext()
            }
            prepareAsync()
        }
    }

    private fun postProgress() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                mediaPlayer?.let { mp ->
                    if (isPlaying) onProgress?.invoke(mp.currentPosition, mp.duration)
                }
                handler.postDelayed(this, 500)
            }
        }, 500)
    }

    private fun updateNotification() {
        val song = currentSong()
        val title = song?.title ?: "Musicar Player"
        val artist = song?.artist ?: if (isPlaying) "Memutar musik" else "Dijeda"
        val notifManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notifManager.notify(1, buildNotification(title, artist))
    }

    private fun buildNotification(title: String, text: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Playback",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "musicar_playback"
    }
}
