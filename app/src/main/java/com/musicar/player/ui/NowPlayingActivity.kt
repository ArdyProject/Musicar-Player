package com.musicar.player.ui

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import coil.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.ListenableFuture
import com.musicar.player.R
import com.musicar.player.data.LrcParser
import com.musicar.player.data.LyricLine
import com.musicar.player.data.LyricsRepository
import com.musicar.player.data.PreferencesManager
import com.musicar.player.databinding.ActivityNowPlayingBinding
import com.musicar.player.service.MusicPlaybackService
import com.musicar.player.util.AudioCoverModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class NowPlayingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNowPlayingBinding
    private lateinit var lyricsAdapter: LyricsAdapter

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var seekJob: Job? = null
    private var isUserSeeking = false
    private var sleepTimer: CountDownTimer? = null

    private var isLyricsVisible = false
    private var currentLyrics: List<LyricLine> = emptyList()

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val sessionId = MusicPlaybackService.audioSessionIdFlow.value
            if (sessionId > 0) {
                binding.visualizerView.attachAudioSession(sessionId)
            }
        }
    }

    private val openLrcLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val loaded = LyricsRepository.loadLyricsFromUri(this@NowPlayingActivity, uri)
                if (loaded.isNotEmpty()) {
                    applyLoadedLyrics(loaded)
                    if (!isLyricsVisible) toggleLyricsView(true)
                    Toast.makeText(
                        this@NowPlayingActivity,
                        "Loaded ${loaded.size} lyric lines",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this@NowPlayingActivity,
                        "Invalid or empty .lrc file",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNowPlayingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupLyricsRecyclerView()
        setupControls()
        observeAudioSessionForVisualizer()
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, MusicPlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener({
            val controller = controllerFuture?.get() ?: return@addListener
            mediaController = controller
            attachListener(controller)
            updateFullUi(controller)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        seekJob?.cancel()
        binding.visualizerView.releaseVisualizer()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        super.onStop()
    }

    override fun onDestroy() {
        sleepTimer?.cancel()
        super.onDestroy()
    }

    private fun setupLyricsRecyclerView() {
        lyricsAdapter = LyricsAdapter { line ->
            mediaController?.seekTo(line.timeMs)
        }
        binding.rvLyrics.apply {
            layoutManager = LinearLayoutManager(this@NowPlayingActivity)
            adapter = lyricsAdapter
        }
    }

    private fun observeAudioSessionForVisualizer() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                MusicPlaybackService.audioSessionIdFlow.collect { sessionId ->
                    if (sessionId > 0) {
                        binding.visualizerView.attachAudioSession(sessionId)
                    }
                }
            }
        }
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener { finish() }

        binding.btnLyricsToggle.setOnClickListener {
            toggleLyricsView(!isLyricsVisible)
        }

        binding.btnImportLrc.setOnClickListener {
            openLrcLauncher.launch(arrayOf("*/*"))
        }

        binding.btnSleepTimer.setOnClickListener { showSleepTimerDialog() }

        binding.btnPlayPause.setOnClickListener {
            val controller = mediaController ?: return@setOnClickListener
            if (controller.isPlaying) controller.pause() else controller.play()
        }

        binding.btnNext.setOnClickListener {
            mediaController?.seekToNextMediaItem()
        }

        binding.btnPrevious.setOnClickListener {
            val controller = mediaController ?: return@setOnClickListener
            if (controller.currentPosition > 3000L) {
                controller.seekTo(0L)
            } else {
                controller.seekToPreviousMediaItem()
            }
        }

        binding.btnShuffle.setOnClickListener {
            val controller = mediaController ?: return@setOnClickListener
            controller.shuffleModeEnabled = !controller.shuffleModeEnabled
            updateModeIcons(controller)
        }

        binding.btnRepeat.setOnClickListener {
            val controller = mediaController ?: return@setOnClickListener
            controller.repeatMode = when (controller.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            updateModeIcons(controller)
        }

        binding.btnFavorite.setOnClickListener {
            val trackId = mediaController?.currentMediaItem?.mediaId?.toLongOrNull() ?: return@setOnClickListener
            val isNowFav = PreferencesManager.toggleFavorite(trackId)
            updateFavoriteIcon(trackId)
            Toast.makeText(
                this,
                if (isNowFav) "Added to Favorites" else "Removed from Favorites",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tvCurrentTime.text = formatTime(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = false
                seekBar?.let { mediaController?.seekTo(it.progress.toLong()) }
            }
        })
    }

    private fun toggleLyricsView(show: Boolean) {
        isLyricsVisible = show
        val activeColor = ContextCompat.getColor(this, R.color.accent_emerald)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        if (isLyricsVisible) {
            binding.lyricsOverlayContainer.visibility = View.VISIBLE
            binding.btnLyricsToggle.setColorFilter(activeColor)
        } else {
            binding.lyricsOverlayContainer.visibility = View.GONE
            binding.btnLyricsToggle.setColorFilter(inactiveColor)
        }
    }

    private fun attachListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                binding.btnPlayPause.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
                val sessionId = MusicPlaybackService.audioSessionIdFlow.value
                if (sessionId > 0) {
                    binding.visualizerView.attachAudioSession(sessionId)
                }
                binding.visualizerView.setPlaying(isPlaying)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                updateFullUi(controller)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                updateModeIcons(controller)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                updateModeIcons(controller)
            }
        })
    }

    private fun updateFullUi(controller: MediaController) {
        val item = controller.currentMediaItem ?: return
        val metadata = item.mediaMetadata
        val extras = metadata.extras

        val title = metadata.title?.toString() ?: "Unknown Track"
        val artist = metadata.artist?.toString() ?: "Unknown Artist"
        val album = metadata.albumTitle?.toString() ?: "Unknown Album"

        binding.tvTrackTitle.text = title
        binding.tvTrackArtist.text = artist
        binding.tvTrackAlbum.text = album

        val audioUriStr = extras?.getString(MusicPlaybackService.EXTRA_AUDIO_URI)
        val audioUri = if (!audioUriStr.isNullOrBlank()) Uri.parse(audioUriStr) else Uri.EMPTY

        // Full-bleed edge-to-edge MP3 thumbnail cover art
        binding.ivCoverArt.load(AudioCoverModel(audioUri, metadata.artworkUri)) {
            crossfade(true)
            placeholder(R.drawable.ic_music_note)
            error(R.drawable.ic_music_note)
        }

        val sessionId = MusicPlaybackService.audioSessionIdFlow.value
        if (sessionId > 0) {
            binding.visualizerView.attachAudioSession(sessionId)
        }
        binding.btnPlayPause.setImageResource(
            if (controller.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
        binding.visualizerView.setPlaying(controller.isPlaying)

        val trackId = item.mediaId.toLongOrNull() ?: -1L
        updateFavoriteIcon(trackId)
        updateModeIcons(controller)

        // Automatically scan & load matching .lrc lyrics
        val filePath = extras?.getString(MusicPlaybackService.EXTRA_FILE_PATH).orEmpty()
        val lrcPath = extras?.getString(MusicPlaybackService.EXTRA_LRC_PATH)
        val lrcUriStr = extras?.getString(MusicPlaybackService.EXTRA_LRC_URI)
        val lrcUri = if (!lrcUriStr.isNullOrBlank()) Uri.parse(lrcUriStr) else null

        lifecycleScope.launch {
            val lyrics = LyricsRepository.loadLyrics(
                context = this@NowPlayingActivity,
                audioFilePath = filePath,
                title = title,
                artist = artist,
                explicitLrcPath = lrcPath,
                explicitLrcUri = lrcUri
            )
            applyLoadedLyrics(lyrics)
        }

        startSeekBarLoop(controller)
    }

    private fun applyLoadedLyrics(lyrics: List<LyricLine>) {
        currentLyrics = lyrics
        lyricsAdapter.submitLyrics(lyrics)

        if (lyrics.isEmpty()) {
            binding.tvNoLyricsMessage.visibility = View.VISIBLE
            binding.rvLyrics.visibility = View.GONE
            binding.tvLiveLyricBanner.visibility = View.GONE
        } else {
            binding.tvNoLyricsMessage.visibility = View.GONE
            binding.rvLyrics.visibility = View.VISIBLE
            binding.tvLiveLyricBanner.visibility = View.VISIBLE
            binding.tvLiveLyricBanner.text = lyrics.first().text
        }
    }

    private fun updateFavoriteIcon(trackId: Long) {
        val isFav = trackId != -1L && PreferencesManager.isFavorite(trackId)
        binding.btnFavorite.setImageResource(
            if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border
        )
        binding.btnFavorite.setColorFilter(
            ContextCompat.getColor(
                this,
                if (isFav) R.color.accent_emerald else R.color.text_secondary
            )
        )
    }

    private fun updateModeIcons(controller: MediaController) {
        val activeColor = ContextCompat.getColor(this, R.color.accent_emerald)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        binding.btnShuffle.setColorFilter(
            if (controller.shuffleModeEnabled) activeColor else inactiveColor
        )

        when (controller.repeatMode) {
            Player.REPEAT_MODE_ONE -> {
                binding.btnRepeat.setImageResource(R.drawable.ic_repeat_one)
                binding.btnRepeat.setColorFilter(activeColor)
            }
            Player.REPEAT_MODE_ALL -> {
                binding.btnRepeat.setImageResource(R.drawable.ic_repeat)
                binding.btnRepeat.setColorFilter(activeColor)
            }
            else -> {
                binding.btnRepeat.setImageResource(R.drawable.ic_repeat)
                binding.btnRepeat.setColorFilter(inactiveColor)
            }
        }
    }

    private fun startSeekBarLoop(controller: MediaController) {
        seekJob?.cancel()
        seekJob = lifecycleScope.launch {
            while (isActive) {
                val duration = controller.duration.coerceAtLeast(0L)
                val position = controller.currentPosition.coerceAtLeast(0L)
                binding.seekBar.max = duration.toInt()
                if (!isUserSeeking) {
                    binding.seekBar.progress = position.toInt()
                    binding.tvCurrentTime.text = formatTime(position)
                }
                binding.tvTotalTime.text = formatTime(duration)

                // Sync active .lrc lyric line
                if (currentLyrics.isNotEmpty()) {
                    val activeIdx = LrcParser.findActiveLineIndex(currentLyrics, position)
                    if (activeIdx in currentLyrics.indices) {
                        binding.tvLiveLyricBanner.text = currentLyrics[activeIdx].text
                        if (lyricsAdapter.updateActiveIndex(activeIdx)) {
                            smoothScrollLyricsToCenter(activeIdx)
                        }
                    }
                }

                delay(250L)
            }
        }
    }

    private fun smoothScrollLyricsToCenter(position: Int) {
        val layoutManager = binding.rvLyrics.layoutManager as? LinearLayoutManager ?: return
        val scroller = object : LinearSmoothScroller(this) {
            override fun calculateDtToFit(
                viewStart: Int,
                viewEnd: Int,
                boxStart: Int,
                boxEnd: Int,
                snapPreference: Int
            ): Int {
                return (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)
            }
        }
        scroller.targetPosition = position
        layoutManager.startSmoothScroll(scroller)
    }

    private fun showSleepTimerDialog() {
        val options = arrayOf("Off", "15 Minutes", "30 Minutes", "45 Minutes", "60 Minutes")
        val minutes = intArrayOf(0, 15, 30, 45, 60)

        MaterialAlertDialogBuilder(this)
            .setTitle("Sleep Timer")
            .setItems(options) { _, which ->
                sleepTimer?.cancel()
                val mins = minutes[which]
                if (mins == 0) {
                    binding.btnSleepTimer.setColorFilter(
                        ContextCompat.getColor(this, R.color.text_secondary)
                    )
                    Toast.makeText(this, "Sleep timer turned off", Toast.LENGTH_SHORT).show()
                } else {
                    binding.btnSleepTimer.setColorFilter(
                        ContextCompat.getColor(this, R.color.accent_emerald)
                    )
                    Toast.makeText(this, "Music will pause in $mins minutes", Toast.LENGTH_SHORT).show()
                    sleepTimer = object : CountDownTimer(mins * 60_000L, 1000L) {
                        override fun onTick(millisUntilFinished: Long) {}
                        override fun onFinish() {
                            mediaController?.pause()
                            binding.btnSleepTimer.setColorFilter(
                                ContextCompat.getColor(this@NowPlayingActivity, R.color.text_secondary)
                            )
                        }
                    }.start()
                }
            }
            .show()
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val mins = totalSeconds / 60
        val secs = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
