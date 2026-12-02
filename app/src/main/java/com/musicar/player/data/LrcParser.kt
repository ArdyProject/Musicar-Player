package com.musicar.player.data

data class LyricLine(
    val timeMs: Long,
    val text: String
)

object LrcParser {

    private val timeTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val metadataTagRegex = Regex("""^\[(ar|ti|al|au|by|offset|re|ve|length):.*]$""", RegexOption.IGNORE_CASE)

    fun parse(rawContent: String): List<LyricLine> {
        if (rawContent.isBlank()) return emptyList()

        val parsedLines = mutableListOf<LyricLine>()
        val rawLines = rawContent.lines()
        var foundTimestamps = false

        for (rawLine in rawLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (metadataTagRegex.matches(trimmed)) continue

            val matches = timeTagRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                foundTimestamps = true
                val lyricText = timeTagRegex.replace(trimmed, "").trim()
                val displayText = if (lyricText.isEmpty()) "♪  •  ♪" else lyricText

                for (match in matches) {
                    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                    val fractionStr = match.groupValues[3]
                    val millis = when (fractionStr.length) {
                        0 -> 0L
                        1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
                        else -> fractionStr.take(3).toLongOrNull() ?: 0L
                    }
                    val totalMs = (minutes * 60_000L) + (seconds * 1_000L) + millis
                    parsedLines.add(LyricLine(timeMs = totalMs, text = displayText))
                }
            }
        }

        if (foundTimestamps) {
            return parsedLines.sortedBy { it.timeMs }
        }

        // Fallback for plain text lyrics without timestamps
        return rawLines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, text ->
                LyricLine(timeMs = index * 4000L, text = text)
            }
    }

    fun findActiveLineIndex(lines: List<LyricLine>, currentPositionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var activeIndex = 0
        for (i in lines.indices) {
            if (currentPositionMs >= lines[i].timeMs) {
                activeIndex = i
            } else {
                break
            }
        }
        return activeIndex
    }
}
