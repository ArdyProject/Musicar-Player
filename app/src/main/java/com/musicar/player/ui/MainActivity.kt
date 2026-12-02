package com.musicar.player.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.ListenableFuture
import com.musicar.player.R
import com.musicar.player.data.AudioTrack
import com.musicar.player.data.LocalAudioRepository
import com.musicar.player.data.PreferencesManager
import com.musicar.player.databinding.ActivityMainBinding
import com.musicar.player.service.MusicPlaybackService
import com.musicar.player.util.AudioCoverModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: LocalAudioRepository
    private lateinit var trackAdapter: TrackAdapter

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var welcomeDialog: AlertDialog? = null

    private var allTracks: List<AudioTrack> = emptyList()
    private var displayedTracks: List<AudioTrack> = emptyList()
    private var activeFilterMode = FilterMode.ALL
    private var selectedFolder: String? = null
    private var progressJob: Job? = null

    private enum class FilterMode { ALL, FAVORITES, FOLDER }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            results[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }

        if (audioGranted) {
            loadSongs()
        } else {
            binding.tvEmptyState.visibility = View.VISIBLE
            binding.tvEmptyState.text = getString(R.string.permission_required_message)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = LocalAudioRepository(this)
        setupRecyclerView()
        setupSearchAndFilters()
        setupMiniPlayerControls()
        checkAndShowWelcomePopup()
    }

    private fun checkAndShowWelcomePopup() {
        if (!PreferencesManager.isWelcomePopupSkipped()) {
            showWelcomePopup()
        } else {
            checkPermissionsAndLoad()
        }
    }

    private fun showWelcomePopup() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_welcome, null)

        val ivAppIcon = dialogView.findViewById<ImageView>(R.id.ivAppIcon)
        val tvAppName = dialogView.findViewById<TextView>(R.id.tvAppName)
        val tvAppVersion = dialogView.findViewById<TextView>(R.id.tvAppVersion)
        val tvGithub = dialogView.findViewById<TextView>(R.id.tvGithub)

        ivAppIcon.setImageDrawable(applicationInfo.loadIcon(packageManager))
        tvAppName.text = applicationInfo.loadLabel(packageManager)

        val versionName = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.1.0"
        } catch (e: Exception) {
            "1.1.0"
        }
        tvAppVersion.text = "Versi $versionName"

        tvGithub.setOnClickListener {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ArdyProject"))
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "https://github.com/ArdyProject", Toast.LENGTH_SHORT).show()
            }
        }

        welcomeDialog?.dismiss()
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .setBackground(ContextCompat.getDrawable(this, R.drawable.bg_welcome_dialog))
            .setCancelable(false)
            .setNeutralButton("Skip") { d, _ ->
                // Simpan permanen agar popup tidak muncul lagi selamanya
                PreferencesManager.setWelcomePopupSkippedForever(true)
                d.dismiss()
                checkPermissionsAndLoad()
            }
            .setPositiveButton("OK, Saya Setuju") { d, _ ->
                // Tidak disimpan permanen; popup akan muncul kembali saat aplikasi dibuka berikutnya
                d.dismiss()
                checkPermissionsAndLoad()
            }
            .create()

        dialog.setCanceledOnTouchOutside(false)
        dialog.show()

        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            ?.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            ?.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))

        welcomeDialog = dialog
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, MusicPlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener({
            val controller = controllerFuture?.get() ?: return@addListener
            mediaController = controller
            attachPlayerListener(controller)
            syncUiWithController(controller)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        progressJob?.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        super.onStop()
    }

    override fun onDestroy() {
        welcomeDialog?.dismiss()
        welcomeDialog = null
        super.onDestroy()
    }

    private fun setupRecyclerView() {
        trackAdapter = TrackAdapter(
            onTrackClick = { _, position ->
                playTrackFromDisplayedList(position)
            },
            onFavoriteClick = { track ->
                val isNowFav = PreferencesManager.toggleFavorite(track.id)
                val msg = if (isNowFav) "Added to Favorites" else "Removed from Favorites"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                if (activeFilterMode == FilterMode.FAVORITES) {
                    applyFilters()
                }
            }
        )
        binding.rvTracks.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = trackAdapter
        }
    }

    private fun setupSearchAndFilters() {
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.chipAll.setOnClickListener {
            activeFilterMode = FilterMode.ALL
            selectedFolder = null
            updateChipStyles()
            applyFilters()
        }

        binding.chipFavorites.setOnClickListener {
            activeFilterMode = FilterMode.FAVORITES
            selectedFolder = null
            updateChipStyles()
            applyFilters()
        }

        binding.chipFolders.setOnClickListener {
            showFolderPickerDialog()
        }
    }

    private fun updateChipStyles() {
        val activeColor = ContextCompat.getColor(this, R.color.accent_emerald)
        val inactiveColor = ContextCompat.getColor(this, R.color.surface_card)
        val darkText = ContextCompat.getColor(this, R.color.bg_primary)
        val lightText = ContextCompat.getColor(this, R.color.text_primary)

        binding.chipAll.setBackgroundColor(if (activeFilterMode == FilterMode.ALL) activeColor else inactiveColor)
        binding.chipAll.setTextColor(if (activeFilterMode == FilterMode.ALL) darkText else lightText)

        binding.chipFavorites.setBackgroundColor(if (activeFilterMode == FilterMode.FAVORITES) activeColor else inactiveColor)
        binding.chipFavorites.setTextColor(if (activeFilterMode == FilterMode.FAVORITES) darkText else lightText)

        binding.chipFolders.setBackgroundColor(if (activeFilterMode == FilterMode.FOLDER) activeColor else inactiveColor)
        binding.chipFolders.setTextColor(if (activeFilterMode == FilterMode.FOLDER) darkText else lightText)
        binding.chipFolders.text = selectedFolder ?: getString(R.string.folders)
    }

    private fun showFolderPickerDialog() {
        val folders = allTracks.map { it.folderName }.distinct().sorted()
        if (folders.isEmpty()) {
            Toast.makeText(this, "No audio folders found", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Select Folder")
            .setItems(folders.toTypedArray()) { _, which ->
                selectedFolder = folders[which]
                activeFilterMode = FilterMode.FOLDER
                updateChipStyles()
                applyFilters()
            }
            .show()
    }

    private fun setupMiniPlayerControls() {
        binding.miniPlayerCard.setOnClickListener {
            startActivity(Intent(this, NowPlayingActivity::class.java))
        }

        binding.btnMiniPlayPause.setOnClickListener {
            val controller = mediaController ?: return@setOnClickListener
            if (controller.isPlaying) {
                controller.pause()
            } else {
                controller.play()
            }
        }

        binding.btnMiniNext.setOnClickListener {
            mediaController?.seekToNextMediaItem()
        }
    }

    private fun checkPermissionsAndLoad() {
        val requiredPermissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requiredPermissions.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requiredPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requiredPermissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        // Request RECORD_AUDIO for real-time audio beat spectrum visualization
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requiredPermissions.add(Manifest.permission.RECORD_AUDIO)
        }

        if (requiredPermissions.isEmpty()) {
            loadSongs()
        } else {
            permissionLauncher.launch(requiredPermissions.toTypedArray())
        }
    }

    private fun loadSongs() {
        lifecycleScope.launch {
            allTracks = repository.loadAudioTracks()
            val lrcCount = allTracks.count { it.hasLyrics }
            binding.tvSongCount.text = "${allTracks.size} Tracks • $lrcCount LRC"
            applyFilters()
            mediaController?.let { syncUiWithController(it) }
        }
    }

    private fun applyFilters() {
        val query = binding.etSearch.text?.toString()?.trim()?.lowercase().orEmpty()
        val favoriteIds = PreferencesManager.getFavoriteIds()

        displayedTracks = allTracks.filter { track ->
            val matchesMode = when (activeFilterMode) {
                FilterMode.ALL -> true
                FilterMode.FAVORITES -> favoriteIds.contains(track.id)
                FilterMode.FOLDER -> track.folderName == selectedFolder
            }
            val matchesQuery = query.isEmpty() ||
                track.title.lowercase().contains(query) ||
                track.artist.lowercase().contains(query) ||
                track.album.lowercase().contains(query)

            matchesMode && matchesQuery
        }

        trackAdapter.submitList(displayedTracks)
        binding.tvEmptyState.visibility = if (displayedTracks.isEmpty()) View.VISIBLE else View.GONE
        if (displayedTracks.isEmpty()) {
            binding.tvEmptyState.text = getString(R.string.no_tracks_found)
        }
    }

    private fun playTrackFromDisplayedList(startIndex: Int) {
        val controller = mediaController ?: return
        if (displayedTracks.isEmpty()) return

        val mediaItems = displayedTracks.map { track ->
            val extras = Bundle().apply {
                putString(MusicPlaybackService.EXTRA_AUDIO_URI, track.contentUri.toString())
                putString(MusicPlaybackService.EXTRA_FILE_PATH, track.filePath)
                putString(MusicPlaybackService.EXTRA_LRC_PATH, track.lrcPath)
                putString(MusicPlaybackService.EXTRA_LRC_URI, track.lrcUri?.toString())
            }
            val metadata = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
                .setArtworkUri(track.albumArtUri)
                .setExtras(extras)
                .build()
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(track.contentUri)
                .setMediaMetadata(metadata)
                .build()
        }

        controller.setMediaItems(mediaItems, startIndex, 0L)
        controller.prepare()
        controller.play()
        PreferencesManager.saveLastTrackId(displayedTracks[startIndex].id)
    }

    private fun attachPlayerListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                binding.btnMiniPlayPause.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncUiWithController(controller)
            }
        })
    }

    private fun syncUiWithController(controller: MediaController) {
        val currentItem = controller.currentMediaItem
        if (currentItem == null) {
            binding.miniPlayerCard.visibility = View.GONE
            return
        }

        binding.miniPlayerCard.visibility = View.VISIBLE
        val metadata = currentItem.mediaMetadata
        binding.tvMiniTitle.text = metadata.title ?: "Unknown Track"
        binding.tvMiniArtist.text = metadata.artist ?: "Unknown Artist"
        binding.btnMiniPlayPause.setImageResource(
            if (controller.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )

        val audioUriStr = metadata.extras?.getString(MusicPlaybackService.EXTRA_AUDIO_URI)
        val audioUri = if (!audioUriStr.isNullOrBlank()) Uri.parse(audioUriStr) else Uri.EMPTY

        binding.ivMiniArt.load(AudioCoverModel(audioUri, metadata.artworkUri)) {
            crossfade(true)
            placeholder(R.drawable.ic_music_note)
            error(R.drawable.ic_music_note)
        }

        val currentId = currentItem.mediaId.toLongOrNull() ?: -1L
        trackAdapter.currentPlayingId = currentId
        if (currentId != -1L) {
            PreferencesManager.saveLastTrackId(currentId)
        }

        startMiniProgressUpdater(controller)
    }

    private fun startMiniProgressUpdater(controller: MediaController) {
        progressJob?.cancel()
        progressJob = lifecycleScope.launch {
            while (isActive) {
                val duration = controller.duration.coerceAtLeast(1L)
                val pos = controller.currentPosition.coerceAtLeast(0L)
                val progress = ((pos * 1000L) / duration).toInt().coerceIn(0, 1000)
                binding.miniProgressBar.progress = progress
                delay(500L)
            }
        }
    }
}
