package com.musicar.player.ui

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.ListenableFuture
import com.musicar.player.R
import com.musicar.player.data.PreferencesManager
import com.musicar.player.databinding.ActivityNowPlayingBinding
import com.musicar.player.lyrics.LrcLine
import com.musicar.player.lyrics.LrcRepository
import com.musicar.player.lyrics.LyricsResult
import com.musicar.player.service.MusicPlaybackService
import com.musicar.player.service.PlaybackSessionHolder
import com.musicar.player.util.AlbumArtHelper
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

    private var seekAndLyricsJob: Job? = null
    private var lyricsLoadJob: Job? = null
    private var artworkLoadJob: Job? = null

    private var isUserSeeking = false
    private var isLyricsVisible = false
    private var currentLyrics: LyricsResult? = null
    private var sleepTimer: CountDownTimer? = null

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            binding.visualizerView.attachToAudioSession(PlaybackSessionHolder.audioSessionId)
        }
    }

    private val pickLrcLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val loaded = LrcRepository.loadLyricsFromUri(this@NowPlayingActivity, uri)
                if (loaded != null) {
                    applyLyricsResult(loaded)
                    Toast.makeText(
                        this@NowPlayingActivity,
                        "Lirik dimuat (${loaded.lines.size} baris)",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this@NowPlayingActivity,
                        "Gagal membaca format file .lrc",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()
        binding = ActivityNowPlayingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()
        setupLyricsRecyclerView()
        setupControls()
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
    }

    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootNowPlaying) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topBar.updatePadding(top = sysBars.top + 12)
            binding.bottomPanel.updatePadding(bottom = sysBars.bottom + 20)
            insets
        }
    }

    override fun onStart() {
        super.onStart()
        PlaybackSessionHolder.onSessionIdChanged = { sessionId ->
            runOnUiThread {
                binding.visualizerView.attachToAudioSession(sessionId)
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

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
        seekAndLyricsJob?.cancel()
        PlaybackSessionHolder.onSessionIdChanged = null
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
        lyricsAdapter = LyricsAdapter { clickedLine ->
            mediaController?.seekTo(clickedLine.timeMs)
        }
        binding.rvLyrics.apply {
            layoutManager = LinearLayoutManager(this@NowPlayingActivity)
            adapter = lyricsAdapter
        }
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener { finish() }

        binding.btnLyrics.setOnClickListener {
            isLyricsVisible = !isLyricsVisible
            updateLyricsVisibility()
        }

        binding.btnPickLrc.setOnClickListener {
            pickLrcLauncher.launch(arrayOf("*/*"))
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

    private fun updateLyricsVisibility() {
        val activeColor = ContextCompat.getColor(this, R.color.accent_emerald_light)
        val normalColor = ContextCompat.getColor(this, R.color.text_primary)

        if (isLyricsVisible) {
            binding.lyricsContainer.visibility = View.VISIBLE
            binding.btnLyrics.setColorFilter(activeColor)
            val hasLines = currentLyrics?.lines?.isNotEmpty() == true
            binding.rvLyrics.visibility = if (hasLines) View.VISIBLE else View.GONE
            binding.emptyLyricsLayout.visibility = if (hasLines) View.GONE else View.VISIBLE
        } else {
            binding.lyricsContainer.visibility = View.GONE
            binding.btnLyrics.setColorFilter(
                if (currentLyrics != null) activeColor else normalColor
            )
        }
    }

    private fun attachListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                binding.btnPlayPause.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
                binding.visualizerView.attachToAudioSession(PlaybackSessionHolder.audioSessionId)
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
        val filePath = extras?.getString("FILE_PATH")
        val contentUri = extras?.getString("CONTENT_URI")?.let { Uri.parse(it) }
            ?: item.localConfiguration?.uri
        val albumArtUri = extras?.getString("ALBUM_ART_URI")?.let { Uri.parse(it) }
            ?: metadata.artworkUri

        binding.tvTrackTitle.text = title
        binding.tvTrackArtist.text = artist
        binding.tvTrackAlbum.text = album

        // Load high-resolution full-screen thumbnail
        artworkLoadJob?.cancel()
        artworkLoadJob = lifecycleScope.launch {
            val bitmap = AlbumArtHelper.extractHighResArtwork(
                context = this@NowPlayingActivity,
                contentUri = contentUri,
                albumArtUri = albumArtUri,
                filePath = filePath
            )
            AlbumArtHelper.applyFullScreenArtwork(binding.ivCoverArt, bitmap)
        }

        // Automatically scan for matching .lrc lyrics
        scanLyricsAutomatically(title, artist, filePath, contentUri)

        binding.btnPlayPause.setImageResource(
            if (controller.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
        binding.visualizerView.attachToAudioSession(PlaybackSessionHolder.audioSessionId)
        binding.visualizerView.setPlaying(controller.isPlaying)

        val trackId = item.mediaId.toLongOrNull() ?: -1L
        updateFavoriteIcon(trackId)
        updateModeIcons(controller)
        startSeekAndLyricsLoop(controller)
    }

    private fun scanLyricsAutomatically(
        title: String,
        artist: String,
        filePath: String?,
        contentUri: Uri?
    ) {
        lyricsLoadJob?.cancel()
        currentLyrics = null
        binding.tvLrcBadge.visibility = View.GONE
        lyricsAdapter.submitLyrics(emptyList())
        updateLyricsVisibility()

        lyricsLoadJob = lifecycleScope.launch {
            val result = LrcRepository.findLyricsForTrack(
                context = this@NowPlayingActivity,
                title = title,
                artist = artist,
                filePath = filePath,
                contentUri = contentUri
            )
            applyLyricsResult(result)
        }
    }

    private fun applyLyricsResult(result: LyricsResult?) {
        currentLyrics = result
        if (result != null && result.lines.isNotEmpty()) {
            binding.tvLrcBadge.visibility = View.VISIBLE
            binding.tvLrcBadge.text = if (result.isSynced) "LRC SYNCED" else "LYRICS"
            lyricsAdapter.submitLyrics(result.lines)
        } else {
            binding.tvLrcBadge.visibility = View.GONE
            lyricsAdapter.submitLyrics(emptyList())
        }
        updateLyricsVisibility()
    }

    private fun updateFavoriteIcon(trackId: Long) {
        val isFav = trackId != -1L && PreferencesManager.isFavorite(trackId)
        binding.btnFavorite.setImageResource(
            if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border
        )
        binding.btnFavorite.setColorFilter(
            ContextCompat.getColor(
                this,
                if (isFav) R.color.accent_emerald_light else R.color.text_primary
            )
        )
    }

    private fun updateModeIcons(controller: MediaController) {
        val activeColor = ContextCompat.getColor(this, R.color.accent_emerald_light)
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

    private fun startSeekAndLyricsLoop(controller: MediaController) {
        seekAndLyricsJob?.cancel()
        seekAndLyricsJob = lifecycleScope.launch {
            while (isActive) {
                val duration = controller.duration.coerceAtLeast(0L)
                val position = controller.currentPosition.coerceAtLeast(0L)

                binding.seekBar.max = duration.toInt()
                if (!isUserSeeking) {
                    binding.seekBar.progress = position.toInt()
                    binding.tvCurrentTime.text = formatTime(position)
                }
                binding.tvTotalTime.text = formatTime(duration)

                // Synchronize .lrc active line with current playback position
                val lyrics = currentLyrics
                if (lyrics != null && lyrics.isSynced && lyrics.lines.isNotEmpty()) {
                    val newIndex = findActiveLyricIndex(lyrics.lines, position)
                    if (newIndex != -1 && newIndex != lyricsAdapter.activeIndex) {
                        lyricsAdapter.activeIndex = newIndex
                        if (isLyricsVisible) {
                            smoothScrollLyricToCenter(newIndex)
                        }
                    }
                }

                delay(120L)
            }
        }
    }

    private fun findActiveLyricIndex(lines: List<LrcLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.size - 1
        var result = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs + 150L) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    private fun smoothScrollLyricToCenter(position: Int) {
        val layoutManager = binding.rvLyrics.layoutManager as? LinearLayoutManager ?: return
        val smoothScroller = object : LinearSmoothScroller(this) {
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
        smoothScroller.targetPosition = position
        layoutManager.startSmoothScroll(smoothScroller)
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
                        ContextCompat.getColor(this, R.color.text_primary)
                    )
                    Toast.makeText(this, "Sleep timer turned off", Toast.LENGTH_SHORT).show()
                } else {
                    binding.btnSleepTimer.setColorFilter(
                        ContextCompat.getColor(this, R.color.accent_emerald_light)
                    )
                    Toast.makeText(this, "Music will pause in $mins minutes", Toast.LENGTH_SHORT).show()
                    sleepTimer = object : CountDownTimer(mins * 60_000L, 1000L) {
                        override fun onTick(millisUntilFinished: Long) {}
                        override fun onFinish() {
                            mediaController?.pause()
                            binding.btnSleepTimer.setColorFilter(
                                ContextCompat.getColor(this@NowPlayingActivity, R.color.text_primary)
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
