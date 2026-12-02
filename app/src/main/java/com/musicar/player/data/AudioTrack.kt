package com.musicar.player.data

import android.net.Uri
import java.util.Locale

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: Uri,
    val albumArtUri: Uri,
    val folderName: String,
    val filePath: String = "",
    val lrcPath: String? = null,
    val lrcUri: Uri? = null
) {
    val hasLyrics: Boolean
        get() = !lrcPath.isNullOrBlank() || lrcUri != null

    fun formattedDuration(): String {
        val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
