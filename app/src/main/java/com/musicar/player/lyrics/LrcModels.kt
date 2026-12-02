package com.musicar.player.lyrics

data class LrcLine(
    val timeMs: Long,
    val text: String
)

data class LyricsResult(
    val lines: List<LrcLine>,
    val isSynced: Boolean,
    val sourceLabel: String
)
